package com.xpsb.eip.profile;

import com.xpsb.eip.domain.UserProfile;
import com.xpsb.eip.repository.UserProfileRepository;
import com.xpsb.eip.service.BadRequestException;
import com.xpsb.eip.service.ConflictException;
import com.xpsb.eip.service.NotFoundException;
import com.xpsb.eip.service.UnprocessableException;
import com.xpsb.eip.web.dto.ProfileUpdateRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * Read/update of the singleton {@code user_profile}. The PATCH uses the same optimistic-lock
 * contract as the review flow — the client sends the {@code version} it read; a stale edit
 * gets 409 instead of silently clobbering. Values are validated to clean 4xx here (the DB
 * CHECK constraints are the backstop).
 */
@Service
public class ProfileService {

    private final UserProfileRepository profiles;

    public ProfileService(UserProfileRepository profiles) {
        this.profiles = profiles;
    }

    @Transactional(readOnly = true)
    public UserProfile get() {
        return profiles.findById(UserProfileRepository.SINGLETON_ID)
                .orElseThrow(() -> new NotFoundException("no profile"));
    }

    @Transactional
    public UserProfile update(ProfileUpdateRequest req) {
        UserProfile p = get();

        if (req.version() == null) {
            throw new BadRequestException("version is required (send the version you read)");
        }
        if (!req.version().equals(p.getVersion())) {
            throw new ConflictException("stale edit: profile is at version " + p.getVersion()
                    + ", you sent " + req.version());
        }
        if (req.monthlyIncome() != null && req.monthlyIncome().signum() < 0) {
            throw new UnprocessableException("monthly income cannot be negative");
        }
        if (req.savingsTargetPct() != null
                && (req.savingsTargetPct().signum() < 0 || req.savingsTargetPct().compareTo(BigDecimal.valueOf(100)) > 0)) {
            throw new UnprocessableException("savings target must be between 0 and 100 percent");
        }
        if (req.birthYear() != null && (req.birthYear() < 1900 || req.birthYear() > LocalDate.now().getYear())) {
            throw new UnprocessableException("birth year must be between 1900 and this year");
        }
        if (req.liquidSavings() != null && req.liquidSavings().signum() < 0) {
            throw new UnprocessableException("liquid savings cannot be negative");
        }

        p.setMonthlyIncome(req.monthlyIncome());
        p.setBirthYear(req.birthYear());
        if (req.savingsTargetPct() != null) {          // NOT NULL column — leave as-is if omitted
            p.setSavingsTargetPct(req.savingsTargetPct());
        }
        p.setLiquidSavings(req.liquidSavings());
        p.setLiquidSavingsAsOf(req.liquidSavingsAsOf());
        p.setUpdatedAt(OffsetDateTime.now());
        return profiles.saveAndFlush(p);
    }
}
