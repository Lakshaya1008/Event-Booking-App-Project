package com.event.tickets.domain.entities;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.BatchSize;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

@Entity
@Table(name = "events")
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Event {

    @Id
    @Column(name = "id", updatable = false, nullable = false)
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "event_start")
    private Instant start;

    @Column(name = "event_end")
    private Instant end;

    @Column(name = "venue", nullable = false)
    private String venue;

    @Column(name = "sales_start")
    private Instant salesStart;

    @Column(name = "sales_end")
    private Instant salesEnd;

    @Column(name = "status", nullable = false)
    @Enumerated(EnumType.STRING)
    private EventStatusEnum status;

    /**
     * Optional venue capacity limit enforced at ticket purchase time.
     * When set, total tickets sold across ALL ticket types for this event
     * cannot exceed this number. Null means no event-level cap
     * (capacity is managed per ticket type via totalAvailable).
     *
     * Nullable — existing events without this field are unaffected.
     * Hibernate adds the column automatically via ddl-auto=update.
     */
    @Column(name = "max_capacity")
    private Integer maxCapacity;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "organizer_id")
    private User organizer;

    @ManyToMany(mappedBy = "attendingEvents")
    @Builder.Default
    private List<User> attendees = new ArrayList<>();

    // Inverse side: JPA writes user_staffing_events only from User.staffingEvents.
    // Use addStaff/removeStaff, which update both sides.
    @ManyToMany(mappedBy = "staffingEvents")
    @Builder.Default
    private List<User> staff = new ArrayList<>();

    @OneToMany(mappedBy = "event", cascade = CascadeType.ALL, orphanRemoval = true)
    @BatchSize(size = 50) // load ticket types for a page of events in one query, not one per event
    @Builder.Default
    private List<TicketType> ticketTypes = new ArrayList<>();

    @CreatedDate
    @Column(name = "created_at", updatable = false, nullable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version")
    private Long version;

    /** When sales stop: the sales end, or the event start when there is none. Null means no date, so nothing to sell. */
    public Instant salesCloseAt() {
        return salesEnd != null ? salesEnd : start;
    }

    public boolean hasStaff(UUID userId) {
        return staff.stream().anyMatch(s -> s.getId().equals(userId));
    }

    /** Adds a staff member on both sides of the link, so it is saved. No-op if already staff. */
    public void addStaff(User user) {
        if (hasStaff(user.getId())) {
            return;
        }
        staff.add(user);
        if (user.getStaffingEvents().stream().noneMatch(e -> Objects.equals(e.getId(), id))) {
            user.getStaffingEvents().add(this);
        }
    }

    /** Removes a staff member on both sides of the link. Returns false if they were not staff. */
    public boolean removeStaff(UUID userId) {
        User member = staff.stream().filter(s -> s.getId().equals(userId)).findFirst().orElse(null);
        if (member == null) {
            return false;
        }
        staff.remove(member);
        member.getStaffingEvents().removeIf(e -> Objects.equals(e.getId(), id));
        return true;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        Event event = (Event) o;
        return java.util.Objects.equals(id, event.id);
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hash(id);
    }
}