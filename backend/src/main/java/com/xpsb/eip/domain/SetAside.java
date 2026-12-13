package com.xpsb.eip.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Mapping of {@code set_aside} (V7, Phase 13.3): money put aside each month for a big purchase
 * or a yearly bill. The monthly amount lives in {@link SetAsideAmount}, date-versioned; the
 * balance is worked out by {@link com.xpsb.eip.setaside.SetAsideService}, never stored. Months
 * from {@code closedOn} on add nothing. Only that service writes it.
 */
@Entity
@Table(name = "set_aside")
public class SetAside {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    private BigDecimal target;

    @Column(name = "started_on", nullable = false)
    private LocalDate startedOn;

    @Column(name = "closed_on")
    private LocalDate closedOn;

    @Version
    @Column(nullable = false)
    private Long version;

    protected SetAside() { /* JPA */ }

    public SetAside(String name, BigDecimal target, LocalDate startedOn) {
        this.name = name;
        this.target = target;
        this.startedOn = startedOn;
    }

    public Long getId() { return id; }
    public String getName() { return name; }
    public BigDecimal getTarget() { return target; }
    public LocalDate getStartedOn() { return startedOn; }
    public LocalDate getClosedOn() { return closedOn; }
    public Long getVersion() { return version; }

    public void setName(String name) { this.name = name; }
    public void setTarget(BigDecimal target) { this.target = target; }
    public void closeFrom(LocalDate monthStart) { this.closedOn = monthStart; }
}
