package com.event.tickets.services.impl;

import com.event.tickets.domain.dtos.CreateDiscountRequestDto;
import com.event.tickets.domain.entities.Discount;
import com.event.tickets.domain.entities.DiscountType;
import com.event.tickets.domain.entities.TicketStatusEnum;
import com.event.tickets.domain.entities.TicketType;
import com.event.tickets.exceptions.DiscountAlreadyExistsException;
import com.event.tickets.exceptions.DiscountNotFoundException;
import com.event.tickets.exceptions.InvalidInputException;
import com.event.tickets.exceptions.TicketTypeNotFoundException;
import com.event.tickets.repositories.DiscountRepository;
import com.event.tickets.repositories.TicketRepository;
import com.event.tickets.repositories.TicketTypeRepository;
import com.event.tickets.services.AuthorizationService;
import com.event.tickets.services.DiscountService;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class DiscountServiceImpl implements DiscountService {

    private final DiscountRepository discountRepository;
    private final TicketTypeRepository ticketTypeRepository;
    private final TicketRepository ticketRepository;
    private final AuthorizationService authorizationService;

    // ── CREATE ────────────────────────────────────────────────────────────────

    @Override
    @Transactional
    public Discount createDiscount(UUID organizerId, UUID eventId, UUID ticketTypeId,
                                   CreateDiscountRequestDto request) {
        log.info("Creating discount for ticket type {} by organizer {}", ticketTypeId, organizerId);

        TicketType ticketType = requireOwnedTicketType(organizerId, eventId, ticketTypeId);

        if (ticketType.getPrice() == null || ticketType.getPrice().compareTo(BigDecimal.ZERO) <= 0) {
            // A discount on a free ticket type made every purchase of it fail.
            throw new InvalidInputException("Discounts can't be added to a free ticket type.");
        }

        validateDiscountRequest(request, true);  // enforceValidFromFuture = true on create

        // active defaults to true, so check whenever the new discount will be active,
        // not only when the request says "active": true explicitly.
        boolean activeValue = request.getActive() != null ? request.getActive() : true;
        if (activeValue &&
                discountRepository.existsActiveDiscountForTicketType(ticketTypeId, LocalDateTime.now())) {
            throw new DiscountAlreadyExistsException(String.format(
                    "An active discount already exists for ticket type %s. " +
                            "Only one active discount per ticket type is allowed.", ticketTypeId));
        }

        Discount discount = Discount.builder()
                .ticketType(ticketType)
                .discountType(request.getDiscountType())
                .value(request.getValue())
                .validFrom(request.getValidFrom())
                .validTo(request.getValidTo())
                .active(activeValue)
                .description(request.getDescription())
                .createdBy(organizerId)
                .build();

        Discount saved = discountRepository.save(discount);
        log.info("Created discount {} for ticket type {}", saved.getId(), ticketTypeId);
        return saved;
    }

    // ── UPDATE ────────────────────────────────────────────────────────────────

    @Override
    @Transactional
    public Discount updateDiscount(UUID organizerId, UUID eventId, UUID ticketTypeId,
                                   UUID discountId, CreateDiscountRequestDto request) {
        log.info("Updating discount {} by organizer {}", discountId, organizerId);

        requireOwnedTicketType(organizerId, eventId, ticketTypeId);
        Discount existing = requireDiscountOfTicketType(discountId, ticketTypeId);

        // Full-price tickets (discountApplied = 0) are not affected by discount definition changes.
        boolean changingTypeOrValue =
                !existing.getDiscountType().equals(request.getDiscountType()) ||
                        existing.getValue().compareTo(request.getValue()) != 0;

        if (changingTypeOrValue) {
            int discountedTicketsSold = ticketRepository.countDiscountedActiveByTicketTypeId(
                    ticketTypeId, TicketStatusEnum.CANCELLED, BigDecimal.ZERO);
            if (discountedTicketsSold > 0) {
                throw new InvalidInputException(String.format(
                        "Cannot change discount type or value for ticket type '%s' — " +
                                "%d active ticket(s) were sold with this discount applied. " +
                                "The original pricing is recorded on each ticket (originalPrice, pricePaid, discountApplied). " +
                                "Changing the discount definition now would make the Discount record inconsistent " +
                                "with the ticket audit trail. " +
                                "To apply a different discount, deactivate this one (set active=false) and create a new discount.",
                        ticketTypeId, discountedTicketsSold));
            }
        }

        validateDiscountRequest(request, false);  // enforceValidFromFuture = false on update

        // Check against the discount as it will be after this update. Checking only
        // "inactive -> active" missed extending an expired-but-active discount while a
        // newer one exists, which left two current discounts and broke purchases.
        LocalDateTime now = LocalDateTime.now();
        boolean willBeActive = request.getActive() != null ? request.getActive() : existing.isActive();
        if (willBeActive && request.getValidTo().isAfter(now)
                && discountRepository.existsOtherActiveDiscountForTicketType(ticketTypeId, now, discountId)) {
            throw new DiscountAlreadyExistsException(String.format(
                    "Cannot activate or extend discount %s. Another active discount exists for ticket type %s.",
                    discountId, ticketTypeId));
        }

        existing.setDiscountType(request.getDiscountType());
        existing.setValue(request.getValue());
        existing.setValidFrom(request.getValidFrom());
        existing.setValidTo(request.getValidTo());
        if (request.getActive() != null) existing.setActive(request.getActive());
        if (request.getDescription() != null) existing.setDescription(request.getDescription());

        Discount updated = discountRepository.save(existing);
        log.info("Updated discount {}", discountId);
        return updated;
    }

    // ── DELETE ────────────────────────────────────────────────────────────────

    @Override
    @Transactional
    public void deleteDiscount(UUID organizerId, UUID eventId, UUID ticketTypeId, UUID discountId) {
        requireOwnedTicketType(organizerId, eventId, ticketTypeId);
        Discount existing = requireDiscountOfTicketType(discountId, ticketTypeId);
        discountRepository.delete(existing);
        log.info("Deleted discount {}", discountId);
    }

    // ── READ ──────────────────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public Optional<Discount> getDiscount(UUID organizerId, UUID eventId,
                                          UUID ticketTypeId, UUID discountId) {
        requireOwnedTicketType(organizerId, eventId, ticketTypeId);
        return discountRepository.findById(discountId)
                .filter(d -> d.getTicketType().getId().equals(ticketTypeId));
    }

    @Override
    @Transactional(readOnly = true)
    public List<Discount> listDiscounts(UUID organizerId, UUID eventId, UUID ticketTypeId) {
        requireOwnedTicketType(organizerId, eventId, ticketTypeId);
        return discountRepository.findAllByTicketTypeId(ticketTypeId);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Discount> findActiveDiscount(UUID ticketTypeId) {
        return discountRepository.findActiveDiscount(ticketTypeId, LocalDateTime.now());
    }

    @Override
    public BigDecimal calculateFinalPrice(BigDecimal basePrice, Discount discount) {
        if (basePrice == null || basePrice.compareTo(BigDecimal.ZERO) <= 0)
            throw new InvalidInputException("Base price must be positive");
        if (discount == null) return basePrice;
        return discount.calculateFinalPrice(basePrice);
    }

    // ── PRIVATE HELPERS ───────────────────────────────────────────────────────

    /**
     * The caller must own the event, and the ticket type must belong to that event.
     * Checking only the event let an organizer pass their own event ID with another
     * organizer's ticket type and reach that organizer's discounts.
     *
     * Loading the ticket type here also keeps it in the session, so response mapping
     * (ticketType.name) works after the transaction ends.
     */
    private TicketType requireOwnedTicketType(UUID organizerId, UUID eventId, UUID ticketTypeId) {
        authorizationService.requireOrganizerAccess(organizerId, eventId);
        return ticketTypeRepository.findByIdAndEventId(ticketTypeId, eventId)
                .orElseThrow(() -> new TicketTypeNotFoundException(
                        String.format("Ticket type %s not found for event %s", ticketTypeId, eventId)));
    }

    private Discount requireDiscountOfTicketType(UUID discountId, UUID ticketTypeId) {
        return discountRepository.findById(discountId)
                .filter(d -> d.getTicketType().getId().equals(ticketTypeId))
                .orElseThrow(() -> new DiscountNotFoundException(
                        String.format("Discount %s not found for ticket type %s", discountId, ticketTypeId)));
    }

    /**
     * Validates discount request fields.
     *
     * @param enforceValidFromFuture true on CREATE — validFrom must be in the future.
     *                               false on UPDATE — validFrom may be in the past
     *                               (discount period may have already started).
     */
    private void validateDiscountRequest(CreateDiscountRequestDto request, boolean enforceValidFromFuture) {
        if (!request.getValidTo().isAfter(request.getValidFrom()))
            throw new InvalidInputException("Valid to date must be after valid from date");

        if (enforceValidFromFuture && request.getValidFrom().isBefore(LocalDateTime.now())) {
            throw new InvalidInputException(
                    "Valid from date must be in the future for new discounts. " +
                            "A discount cannot start in the past — tickets sold before validFrom would have paid full price.");
        }

        if (request.getDiscountType() == DiscountType.PERCENTAGE) {
            if (request.getValue().compareTo(BigDecimal.ZERO) <= 0 ||
                    request.getValue().compareTo(BigDecimal.valueOf(100)) > 0)
                throw new InvalidInputException("Percentage discount must be between 0 and 100");
        }
        if (request.getDiscountType() == DiscountType.FIXED_AMOUNT) {
            if (request.getValue().compareTo(BigDecimal.ZERO) <= 0)
                throw new InvalidInputException("Fixed amount discount must be positive");
        }
    }
}