package com.event.tickets.services.impl;

import com.event.tickets.domain.entities.Ticket;
import com.event.tickets.repositories.TicketRepository;
import com.event.tickets.services.TicketService;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * TicketServiceImpl - read-only queries for tickets owned by a specific user.
 */
@Service
@RequiredArgsConstructor
public class TicketServiceImpl implements TicketService {

  private final TicketRepository ticketRepository;

  @Override
  @Transactional(readOnly = true)
  public Page<Ticket> listTicketsForUser(UUID userId, Pageable pageable) {
    // id breaks ties, so tickets bought at the same moment never repeat or vanish across pages
    return ticketRepository.findByPurchaserId(userId, PageRequest.of(
        pageable.getPageNumber(), pageable.getPageSize(), pageable.getSort().and(Sort.by("id"))));
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<Ticket> getTicketForUser(UUID userId, UUID ticketId) {
    return ticketRepository.findByIdAndPurchaserId(ticketId, userId);
  }
}
