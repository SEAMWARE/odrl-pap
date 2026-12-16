package org.fiware.odrl.persistence;

import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.transaction.Transactional;
import lombok.extern.slf4j.Slf4j;
import org.fiware.odrl.mapping.MappingResult;

import java.util.List;
import java.util.Optional;

/**
 * Warns at startup about stored policies whose rego predates or-ed permissions: they still require all of their
 * permissions, and re-saving one with several permissions (or a {@code @graph}) widens it to any one of them.
 */
@Slf4j
@ApplicationScoped
public class LegacyPolicyCheck {

    /** Warning listing the ids of the policies to review before they are saved again. */
    private static final String LEGACY_POLICIES_TEMPLATE = "{} stored policies were translated before permissions "
            + "became alternatives. Until saved again, they require all of their permissions; re-saving one with "
            + "several permissions or a @graph allows a request if any one permission holds. Review them: {}";

    @Transactional
    void warnAboutLegacyPolicies(@Observes StartupEvent event) {
        List<String> legacyPolicyIds = PolicyEntity.<PolicyEntity>listAll().stream()
                .filter(LegacyPolicyCheck::isLegacy)
                .map(PolicyEntity::getPolicyId)
                .toList();
        if (!legacyPolicyIds.isEmpty()) {
            log.warn(LEGACY_POLICIES_TEMPLATE, legacyPolicyIds.size(), legacyPolicyIds);
        }
    }

    /** A policy is legacy when its stored rego lacks the default deny that every current translation emits. */
    static boolean isLegacy(PolicyEntity policyEntity) {
        return Optional.ofNullable(policyEntity.getRego())
                .map(Policy::getPolicy)
                .map(rego -> !rego.contains(MappingResult.DEFAULT_DENY))
                .orElse(false);
    }
}
