package org.fiware.odrl.mapping;

import io.quarkus.qute.ImmutableList;
import io.quarkus.runtime.annotations.RegisterForReflection;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.StringJoiner;

/**
 * @author <a href="https://github.com/wistefan">Stefan Wiedemann</a>
 */
@RegisterForReflection
public class MappingResult {


    @Getter
    private boolean failed = false;
    private final List<String> failureReasons = new ArrayList<>();

    private final Set<String> imports = new LinkedHashSet<>();

    /** Alternative rule bodies; the policy allows if all rules of any one group hold. */
    private final List<Set<String>> ruleGroups = new ArrayList<>();

    @Getter
    @Setter
    private String uid;

    /**
     * Default import alias for the generic JSON evaluation utils package
     * ({@code utils.generic}). Always included so that policies using
     * {@code json:*} namespace mappings can reference {@code generic.payload},
     * {@code generic.subject}, etc. The generic helper is always bundled
     * alongside the gateway-specific helper.
     */
    private static final String GENERIC_UTILS_IMPORT = "import data.utils.generic as generic";

    /** Default import alias for the PEP-specific gateway utils package. */
    private static final String HELPER_UTILS_IMPORT = "import data.utils.helper as helper";

    /** Rego v1 import required by all generated policies. */
    private static final String REGO_V1_IMPORT = "import rego.v1";

    /** Denies whenever no rule group holds, so that {@code is_allowed} is never undefined. */
    private static final String DEFAULT_DENY = "default is_allowed := false";

    private static final String RULE_HEAD = "is_allowed if {";
    private static final String RULE_END = "}";

    public MappingResult() {
        imports.add(REGO_V1_IMPORT);
        imports.add(HELPER_UTILS_IMPORT);
        imports.add(GENERIC_UTILS_IMPORT);
    }

    /**
     * Records a failure. Without parameters the reason is taken verbatim, since it may carry {@code %} from the policy.
     */
    public MappingResult addFailure(String reason, String... parameters) {
        failureReasons.add(parameters.length == 0 ? reason : String.format(reason, parameters));
        failed = true;
        return this;
    }

    public List<String> getFailureReasons() {
        return ImmutableList.copyOf(failureReasons);
    }

    public MappingResult addImport(String importPackage) {
        imports.add(String.format("import data.%s", importPackage));
        return this;
    }

    /**
     * Starts a new alternative; rules added afterwards are and-ed with each other, but or-ed with earlier groups.
     */
    public MappingResult startRuleGroup() {
        ruleGroups.add(new LinkedHashSet<>());
        return this;
    }

    /** Adds the rule to the current group, starting the first group if none exists. */
    public MappingResult addRule(String rule) {
        if (ruleGroups.isEmpty()) {
            startRuleGroup();
        }
        ruleGroups.get(ruleGroups.size() - 1).add(rule);
        return this;
    }

    public String getRego(String packageName) {

        StringJoiner regoJoiner = new StringJoiner(System.getProperty("line.separator"));

        regoJoiner.add(String.format("package %s", packageName));
        regoJoiner.add("");
        imports.forEach(regoJoiner::add);
        regoJoiner.add("");
        regoJoiner.add(DEFAULT_DENY);
        ruleGroups.stream()
                .filter(group -> !group.isEmpty())
                .forEach(group -> {
                    regoJoiner.add("");
                    regoJoiner.add(RULE_HEAD);
                    group.forEach(regoJoiner::add);
                    regoJoiner.add(RULE_END);
                });

        return regoJoiner.toString();
    }
}
