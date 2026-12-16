package org.fiware.odrl.mapping;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.RequestScoped;
import jakarta.enterprise.inject.Instance;
import lombok.extern.slf4j.Slf4j;
import org.fiware.odrl.jsonld.EvaluationContext;
import org.fiware.odrl.rego.RegoMethod;
import org.fiware.odrl.rego.RegoString;
import org.fiware.odrl.verification.TypeVerifier;
import org.fiware.odrl.verification.VerificationException;

import java.util.ArrayList;
import java.util.IllegalFormatException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;

import static org.fiware.odrl.mapping.OdrlConstants.ACTION_KEY;
import static org.fiware.odrl.mapping.OdrlConstants.ASSIGNER_KEY;
import static org.fiware.odrl.mapping.OdrlConstants.GRAPH_KEY;
import static org.fiware.odrl.mapping.OdrlConstants.ID_KEY;
import static org.fiware.odrl.mapping.OdrlConstants.ODRL_UID_KEY;
import static org.fiware.odrl.mapping.OdrlConstants.PERMISSION_KEY;
import static org.fiware.odrl.mapping.OdrlConstants.REFINEMENT_KEY;
import static org.fiware.odrl.mapping.OdrlConstants.SUPPORTED_POLICY_TYPES;
import static org.fiware.odrl.mapping.OdrlConstants.TYPE_ASSET;
import static org.fiware.odrl.mapping.OdrlConstants.TYPE_ASSET_COLLECTION;
import static org.fiware.odrl.mapping.OdrlConstants.TYPE_KEY;
import static org.fiware.odrl.mapping.OdrlConstants.TYPE_LOGICAL_CONSTRAINT;
import static org.fiware.odrl.mapping.OdrlConstants.TYPE_PARTY;
import static org.fiware.odrl.mapping.OdrlConstants.TYPE_PARTY_COLLECTION;
import static org.fiware.odrl.mapping.OdrlConstants.TYPE_PERMISSION;
import static org.fiware.odrl.mapping.OdrlConstants.VALUE_KEY;

/**
 * @author <a href="https://github.com/wistefan">Stefan Wiedemann</a>
 */
@Slf4j
@RequestScoped
public class OdrlMapper {

    /**
     * Failure message for a mapping that requires a parameter the policy does not provide. The parameter has to be
     * provided as the value of the namespaced key itself, e.g. {@code "http:bodyValue": "$.my.property"}.
     */
    private static final String MISSING_PARAMETER_TEMPLATE =
            "The %s `%s` requires %d parameter(s), but the policy does not provide a value. Provide it as `\"%s\": \"<value>\"`.";

    /**
     * Failure message for a type that is not configured in the mapping configuration.
     */
    private static final String NO_MAPPING_TEMPLATE = "No mapping for the %s `%s` configured.";

    /**
     * Failure message for a parameter that does not match the pattern the mapping declares, e.g. a
     * {@code http:jwtValue} that is not a dot-notation json-path.
     */
    private static final String INVALID_PARAMETER_TEMPLATE =
            "The value `%3$s` is not a valid parameter for the %1$s `%2$s`, it has to match `%4$s`.";

    /**
     * Failure message for a mapping template that cannot be rendered with the values the policy provides, e.g. one
     * that declares more format parameters than the policy supplies.
     */
    private static final String INVALID_TEMPLATE_TEMPLATE = "The mapping `%s` of the %s `%s` cannot be rendered: %s";

    /**
     * Wraps a member of a logical constraint, so that an undefined member (e.g. a missing jwt claim) counts as
     * {@code false} instead of making the whole member list, and thus the logical constraint, undefined.
     */
    static final String LOGICAL_MEMBER_TEMPLATE = "true in [member_result | member_result := %s]";

    /**
     * Failure message for a permission key the mapper does not evaluate, e.g. a misspelled assignee or constraint.
     */
    private static final String UNKNOWN_PERMISSION_KEY_TEMPLATE = "The permission contains the unknown key `%s`.";

    /**
     * Permission keys that are accepted without a configured mapping.
     */
    private static final Set<String> STRUCTURAL_PERMISSION_KEYS = Set.of(TYPE_KEY, ID_KEY, ODRL_UID_KEY, ACTION_KEY,
            ASSIGNER_KEY);

    private static final NamespacedValue ODRL_AND_SEQUENCE = new NamespacedValue("odrl", "andSequence");
    /**
     * Members of {@code odrl:xone} are never wrapped (recursively), so a missing value keeps it undefined, i.e. denied.
     * Wrapping would let a caller turn a deny into a permit by leaving out a token or body value.
     */
    private static final NamespacedValue ODRL_XONE = new NamespacedValue("odrl", "xone");
    private final ObjectMapper objectMapper;
    private final MappingConfiguration mappingConfiguration;
    private final List<TypeVerifier> typeVerifiers;
    private final LeftOperandMapper leftOperandMapper;
    private final ConstraintMapper constraintMapper;
    private final OperatorMapper operatorMapper;
    private final RightOperandMapper rightOperandMapper;

    private final TopLevelElements topLevelElements = new TopLevelElements();


    private MappingResult mappingResult;

    private EvaluationContext evaluationContext = EvaluationContext.HTTP;

    public OdrlMapper(ObjectMapper objectMapper, MappingConfiguration mappingConfiguration, Instance<TypeVerifier> typeVerifiers, LeftOperandMapper leftOperandMapper, ConstraintMapper constraintMapper, OperatorMapper operatorMapper, RightOperandMapper rightOperandMapper) {
        this.objectMapper = objectMapper;
        this.mappingConfiguration = mappingConfiguration;
        this.typeVerifiers = typeVerifiers.stream().toList();
        this.leftOperandMapper = leftOperandMapper;
        this.constraintMapper = constraintMapper;
        this.operatorMapper = operatorMapper;
        this.rightOperandMapper = rightOperandMapper;
    }

    /**
     * Maps the policy for {@link EvaluationContext#HTTP}, i.e. for evaluation at the API gateway.
     */
    public MappingResult mapOdrl(Map<String, Object> policy) {
        return mapOdrl(policy, EvaluationContext.HTTP);
    }

    /**
     * Maps the policy, emitting the rego-methods configured for the given evaluation context.
     */
    public MappingResult mapOdrl(Map<String, Object> policy, EvaluationContext evaluationContext) {

        this.evaluationContext = evaluationContext;
        mappingResult = new MappingResult();

        try {
            if (policy.containsKey(GRAPH_KEY) && policy.get(GRAPH_KEY) instanceof List<?> theGraph) {
                List<Map<String, Object>> policyMaps = theGraph.stream()
                        .map(this::convertToMap)
                        .toList();
                for (Map<String, Object> policyMap : policyMaps) {
                    mapPolicy(policyMap);
                }
            } else if (policy.containsKey(TYPE_KEY) && isSupportedType(policy.get(TYPE_KEY))) {
                mapPolicy(policy);
            } else {
                mappingResult.addFailure("The odrl does not contain valid policies.");
            }
        } catch (MappingException e) {
            mappingResult.addFailure(e.getMessage());
        }

        return mappingResult;
    }

    private boolean isSupportedType(Object policyType) {
        if (policyType instanceof String policyTypeString) {
            return SUPPORTED_POLICY_TYPES.contains(policyTypeString);
        }
        return false;
    }

    private Optional<String> getUid(Map<String, Object> thePolicy) {
        if (thePolicy.containsKey(ODRL_UID_KEY) && thePolicy.get(ODRL_UID_KEY) instanceof String uidString) {
            return Optional.of(uidString);
        }
        if (thePolicy.containsKey(ID_KEY) && thePolicy.get(ID_KEY) instanceof String uidString) {
            return Optional.of(uidString);
        }
        return Optional.empty();
    }

    private void mapPolicy(Map<String, Object> thePolicy) throws MappingException {
        Optional<String> optionalId = getUid(thePolicy);
        if (optionalId.isPresent()) {
            mappingResult.setUid(optionalId.get());
        } else {
            log.info("The policy {} does not contain a valid uid.", thePolicy);
            mappingResult.addFailure("The policy does not contain a valid UID.");
        }
        if (!thePolicy.containsKey(TYPE_KEY) || !isSupportedType(thePolicy.get(TYPE_KEY))) {
            mappingResult.addFailure("The object is not of a valid type odrl:Policy.");
        }
        if (!thePolicy.containsKey(PERMISSION_KEY)) {
            mappingResult.addFailure("The policy has no permission.");
        }

        if (mappingResult.isFailed()) {
            log.info("Error validation policy: {}", mappingResult.getFailureReasons());
            return;
        }
        // prepare the top-level elements(if present) for later use
        fillTopLevel(thePolicy);

        Object permissionObject = thePolicy.get(PERMISSION_KEY);
        if (permissionObject instanceof List<?> permissionList) {
            for (Object o : permissionList) {
                mapPermission(convertToMap(o));
            }
        } else {
            mapPermission(convertToMap(permissionObject));
        }
    }

    /**
     * Finds the first key present in the given map that matches a configured key for the attribute.
     */
    private Optional<String> findAttributeKey(Map<String, Object> map, OdrlAttribute attribute) {
        return mappingConfiguration.getKeys(attribute).stream()
                .filter(map::containsKey)
                .findFirst();
    }

    /**
     * In certain cases(f.e. policies in the edc) certain elements(e.g. target, assigner, assignee) are created at the top-level of the policy and
     * then be relevant for all sub-elements(f.e. permissions). Therefor we store them for later use.
     */
    private void fillTopLevel(Map<String, Object> thePolicy) {
        Optional.ofNullable(thePolicy.get(ASSIGNER_KEY)).ifPresent(topLevelElements::setAssigner);
        findAttributeKey(thePolicy, OdrlAttribute.ASSIGNEE)
                .ifPresent(key -> topLevelElements.setAssignee(key, thePolicy.get(key)));
        mappingConfiguration.getKeys(OdrlAttribute.TARGET).stream()
                .filter(thePolicy::containsKey)
                // the policy's own uid is not a target; HTTP keeps reading it as one for backwards compatibility
                .filter(key -> evaluationContext == EvaluationContext.HTTP || !ODRL_UID_KEY.equals(key))
                .findFirst()
                .ifPresent(key -> topLevelElements.setTarget(key, thePolicy.get(key)));
    }

    private void verifyObject(Map<String, Object> theObject) throws MappingException {
        for (TypeVerifier typeVerifier : typeVerifiers) {
            for (String type : typeVerifier.verifiableTypes()) {
                try {
                    if (theObject.containsKey(type)) {
                        typeVerifier.verify(theObject.get(type));
                    } else if (theObject.containsKey(TYPE_KEY) && theObject.get(TYPE_KEY).equals(type)) {
                        typeVerifier.verify(theObject);
                    }
                } catch (VerificationException e) {
                    log.debug(String.format("The object %s is not valid.", theObject));
                    throw new MappingException(e.getMessage(), e);
                }
            }
        }
    }

    /**
     * Maps assignee, target, action and constraints of one permission. In {@link EvaluationContext#JSON}, target and
     * assignee are optional and default to "the entity under evaluation" and "any subject".
     */
    private void mapPermission(Map<String, Object> thePermission) throws MappingException {
        // every permission is an alternative way to be allowed
        mappingResult.startRuleGroup();
        if (thePermission.containsKey(TYPE_KEY) && !thePermission.get(TYPE_KEY).equals(TYPE_PERMISSION)) {
            mappingResult.addFailure("The object is not of a valid type odrl:Permission.");
        }
        if (!thePermission.containsKey(ACTION_KEY)) {
            mappingResult.addFailure("The permission does not contain an action.");
        }
        // HTTP keeps them mandatory, so that a mistyped key cannot silently widen a gateway policy
        boolean targetAndAssigneeRequired = evaluationContext == EvaluationContext.HTTP;
        Optional<String> targetKey = findAttributeKey(thePermission, OdrlAttribute.TARGET);
        boolean hasTarget = targetKey.isPresent() || topLevelElements.getTarget().isPresent();
        if (!hasTarget && targetAndAssigneeRequired) {
            mappingResult.addFailure("The permission does not contain a target.");
        }
        Optional<String> assigneeKey = findAttributeKey(thePermission, OdrlAttribute.ASSIGNEE);
        boolean hasAssignee = assigneeKey.isPresent() || topLevelElements.getAssignee().isPresent();
        if (!hasAssignee && targetAndAssigneeRequired) {
            mappingResult.addFailure("The permission does not contain an assignee.");
        }
        // without mandatory target and assignee, an ignored (e.g. misspelled) key would silently widen the permission
        if (evaluationContext == EvaluationContext.JSON) {
            thePermission.keySet().stream()
                    .filter(key -> !isKnownPermissionKey(key))
                    .forEach(key -> mappingResult.addFailure(String.format(UNKNOWN_PERMISSION_KEY_TEMPLATE, key)));
        }

        if (mappingResult.isFailed()) {
            log.info("Error validation permission: {}", mappingResult.getFailureReasons());
            return;
        }

        verifyObject(thePermission);

        mapAction(thePermission.get(ACTION_KEY));

        if (hasAssignee) {
            String resolvedAssigneeKey = assigneeKey.orElseGet(() -> topLevelElements.getAssigneeKey().orElseThrow());
            Object assigneeValue = assigneeKey.map(thePermission::get).orElseGet(() -> topLevelElements.getAssignee().orElseThrow());
            mapAssignee(resolvedAssigneeKey, assigneeValue);
        }

        if (hasTarget) {
            String resolvedTargetKey = targetKey.orElseGet(() -> topLevelElements.getTargetKey().orElseThrow());
            Object targetValue = targetKey.map(thePermission::get).orElseGet(() -> topLevelElements.getTarget().orElseThrow());
            mapTarget(resolvedTargetKey, targetValue);
        }

        for (Map.Entry<String, Object> entry : thePermission.entrySet()) {
            boolean isConstraint = constraintMapper.isConstraint(entry.getKey());
            if (isConstraint) {
                String constraintType = constraintMapper.getType(entry.getKey(), entry.getValue());
                if (entry.getValue() instanceof List<?> constraints) {
                    var constraint = toLogicalConstraintString(constraintType, ODRL_AND_SEQUENCE, constraints, true);
                    mappingResult.addRule(constraint.constraint());
                    constraint.packagesToImport().forEach(mappingResult::addImport);
                } else {
                    mapRefinementObject(constraintType, convertToMap(entry.getValue()));
                }
            }
        }
    }

    private boolean isKnownPermissionKey(String key) {
        return STRUCTURAL_PERMISSION_KEYS.contains(key)
                || mappingConfiguration.getKeys(OdrlAttribute.TARGET).contains(key)
                || mappingConfiguration.getKeys(OdrlAttribute.ASSIGNEE).contains(key)
                || constraintMapper.isConstraint(key);
    }

    private void mapTarget(String targetKey, Object theTarget) throws MappingException {
        NamespacedValue target = getNamespaced(targetKey);

        Optional<String> targetId = getTargetId(theTarget);
        if (targetId.isPresent()) {
            // outside the id lookup, so that a failure to map the id is reported instead of read as "it is a map"
            mapStringTarget(target, targetId.get());
            return;
        }
        Map<String, Object> targetMap = convertToMap(theTarget);

        if (!targetMap.containsKey(TYPE_KEY) || !(targetMap.get(TYPE_KEY) instanceof String type)) {
            mappingResult.addFailure("The target does not have a valid @type.");
            return;
        }

        if (type.equals(TYPE_ASSET)) {
            mapTargetAsset(target, targetMap);
        } else if (type.equals(TYPE_ASSET_COLLECTION)) {
            mapRefinementCollection(targetMap);
        } else {
            mappingResult.addFailure("%s is not a supported target.", type);
        }
    }

    private Optional<String> getTargetId(Object theTarget) {
        try {
            return Optional.of(getStringOrByKey(theTarget, ID_KEY));
        } catch (MappingException e) {
            return Optional.empty();
        }
    }

    private void mapAssignee(String assigneeKey, Object theAssignee) throws MappingException {
        if (mapStringAssignee(assigneeKey, theAssignee)) {
            return;
        }

        Map<String, Object> assigneeMap = convertToMap(theAssignee);

        if (!assigneeMap.containsKey(TYPE_KEY) || !(assigneeMap.get(TYPE_KEY) instanceof String type)) {
            mappingResult.addFailure("The assignee does not have a valid @type.");
            return;
        }

        if (type.equals(TYPE_PARTY)) {
            mapAssigneeParty(assigneeKey, assigneeMap);
        } else if (type.equals(TYPE_PARTY_COLLECTION)) {
            mapRefinementCollection(assigneeMap);
        } else {
            mappingResult.addFailure("%s is not a supported assignee.", type);
        }
    }

    private void mapRefinementCollection(Map<String, Object> theRefinementCollection) throws MappingException {

        verifyObject(theRefinementCollection);

        if (!theRefinementCollection.containsKey(REFINEMENT_KEY)) {
            mappingResult.addFailure("No refinement contained in the collection.");
            return;
        }
        if (theRefinementCollection.get(REFINEMENT_KEY) instanceof List<?> constraintsList) {
            // list of constraints -> and_sequence
            var constraint = toLogicalConstraintString(OdrlConstants.TYPE_LOGICAL_CONSTRAINT, ODRL_AND_SEQUENCE, constraintsList, true);
            mappingResult.addRule(constraint.constraint());
            constraint.packagesToImport().forEach(mappingResult::addImport);
            return;
        }

        Map<String, Object> refinement = convertToMap(theRefinementCollection.get(REFINEMENT_KEY));
        mapRefinementObject(constraintMapper.getType(REFINEMENT_KEY, refinement), refinement);
    }

    private void mapRefinementObject(String type, Map<String, Object> refinementObject) throws MappingException {

        verifyObject(refinementObject);

        if (type.equals(TYPE_LOGICAL_CONSTRAINT)) {
            var constraint = getLogicalConstraint(TYPE_LOGICAL_CONSTRAINT, refinementObject, true);
            mappingResult.addRule(constraint.constraint());
            constraint.packagesToImport().forEach(mappingResult::addImport);
        } else if (constraintMapper.isConstraint(type)) {
            var constraint = getConstraint(type, refinementObject, true);
            mappingResult.addRule(constraint.constraint());
            constraint.packagesToImport().forEach(mappingResult::addImport);
        } else {
            mappingResult.addFailure("The type %s is not supported for refinements.", type);
        }
    }

    private Constraint getLogicalConstraint(String type, Map<String, Object> logicalConstraint, boolean wrapMembers) throws MappingException {

        verifyObject(logicalConstraint);

        String operand = getSupportedOperands().stream()
                .filter(logicalConstraint::containsKey)
                .findAny()
                .orElseThrow(() -> new MappingException("The logical constraint does not contain a supported operand."));
        NamespacedValue namespacedOperand = getNamespaced(operand);
        Object operandObject = logicalConstraint.get(operand);
        if (operandObject instanceof List<?> constraintList) {
            return toLogicalConstraintString(type, namespacedOperand, constraintList, wrapMembers);
        } else {
            Map<String, Object> operandMap = convertToMap(logicalConstraint.get(operand));
            if (operandMap.containsKey(OdrlConstants.LIST_KEY) && operandMap.get(OdrlConstants.LIST_KEY) instanceof List<?> constraintList) {
                return toLogicalConstraintString(type, namespacedOperand, constraintList, wrapMembers);
            }
            throw new MappingException("Only @list is supported as a key in an operand.");
        }
    }

    /**
     * Renders a logical constraint. With {@code wrapMembers}, every member is wrapped in {@link #LOGICAL_MEMBER_TEMPLATE};
     * inside {@code odrl:xone} wrapping is switched off for the whole subtree.
     */
    private Constraint toLogicalConstraintString(String type, NamespacedValue namespacedOperand, List<?> constraints,
                                                 boolean wrapMembers) throws MappingException {
        boolean wrapOwnMembers = wrapMembers && !ODRL_XONE.equals(namespacedOperand);
        StringJoiner constraintListStringJoiner = new StringJoiner(",");
        List<Map<String, Object>> constraintMaps = constraints
                .stream()
                .map(this::convertToMap).toList();
        List<String> packagesToImport = new ArrayList<>();
        for (Map<String, Object> constraintMap : constraintMaps) {
            String concreteType = type;
            // if it's not a specific logical constraint, we need to check the concrete type of the sub elements
            if (type.equalsIgnoreCase(TYPE_LOGICAL_CONSTRAINT)) {
                concreteType = constraintMapper.getTypeFromConstraint(constraintMap);
            }
            var constraint = getConstraint(concreteType, constraintMap, wrapOwnMembers);
            packagesToImport.addAll(constraint.packagesToImport());
            constraintListStringJoiner.add(wrapOwnMembers
                    ? String.format(LOGICAL_MEMBER_TEMPLATE, constraint.constraint())
                    : constraint.constraint());
        }
        String constraintsParameter = String.format("[%s]", constraintListStringJoiner);
        RegoMethod regoOperand = getFromConfig(OdrlAttribute.OPERAND, namespacedOperand);
        packagesToImport.add(regoOperand.regoPackage());
        return new Constraint(formatTemplate(OdrlAttribute.OPERAND, namespacedOperand.toKey(), regoOperand, constraintsParameter),
                packagesToImport);
    }

    private Map<String, Object> convertToMap(Object theObject) {
        return objectMapper.convertValue(theObject, new TypeReference<Map<String, Object>>() {
        });
    }

    private List<String> getSupportedOperands() {
        return mappingConfiguration.get(OdrlAttribute.OPERAND)
                .entrySet()
                .stream()
                .flatMap(namespaceEntry -> {
                    String namespace = namespaceEntry.getKey();
                    return namespaceEntry.getValue().keySet()
                            .stream()
                            .map(operand -> String.format("%s:%s", namespace, operand));
                })
                .toList();
    }

    private Constraint getConstraint(String type, Map<String, Object> constraint, boolean wrapMembers) throws MappingException {
        if (type.equals(TYPE_LOGICAL_CONSTRAINT)) {
            return getLogicalConstraint(type, constraint, wrapMembers);
        }

        String leftOperandKey = leftOperandMapper.getLeftOperandKey(constraint);
        String leftOperandType = leftOperandMapper.getType(leftOperandKey, constraint.get(leftOperandKey));
        Optional<?> leftOperandValue = leftOperandMapper.getValue(leftOperandType, constraint.get(leftOperandKey));

        Object leftOperand;
        if (leftOperandMapper.isBaseType(leftOperandType)) {
            leftOperand = leftOperandValue.orElseGet(null);
        } else {
            RegoMethod leftOperandMethod = getFromConfig(OdrlAttribute.LEFT_OPERAND, getNamespaced(leftOperandType));
            mappingResult.addImport(leftOperandMethod.regoPackage());
            if (leftOperandValue.isPresent()) {
                Object theValue = leftOperandValue.get();
                if (theValue instanceof String stringValue) {
                    leftOperand = formatWithParameter(OdrlAttribute.LEFT_OPERAND, leftOperandType, leftOperandMethod, stringValue);
                } else {
                    leftOperand = formatTemplate(OdrlAttribute.LEFT_OPERAND, leftOperandType, leftOperandMethod, theValue);
                }
            } else {
                leftOperand = getUnparameterizedRegoMethod(OdrlAttribute.LEFT_OPERAND, leftOperandType, leftOperandMethod);
            }
        }

        String operatorKey = operatorMapper.getOperatorKey(constraint);
        String operatorType = operatorMapper.getType(operatorKey, constraint.get(operatorKey));
        RegoMethod operatorMethod = getFromConfig(OdrlAttribute.OPERATOR, getNamespaced(operatorType));

        String rightOperandKey = rightOperandMapper.getRightOperandKey(constraint);
        String rightOperandType = rightOperandMapper.getType(rightOperandKey, constraint.get(rightOperandKey));
        Optional<?> rightOperandValue = rightOperandMapper.getValue(rightOperandType, constraint.get(rightOperandKey));


        String mappedConstraint;

        List<String> regoPackages = new ArrayList<>();

        if (rightOperandValue.isPresent() && rightOperandValue.get() instanceof List<?> valueList) {
            mappedConstraint = formatTemplate(OdrlAttribute.OPERATOR, operatorType, operatorMethod, leftOperand, valueList.stream().map(operand -> {
                if (operand instanceof String stringOperand) {
                    return RegoString.quote(stringOperand);
                } else {
                    return operand;
                }
            }).toList());
            regoPackages.add(operatorMethod.regoPackage());
        } else {
            Object rightOperand;
            if (rightOperandValue.isEmpty()) {
                RegoMethod ro = forContext(rightOperandMapper.getMethod(rightOperandType));
                rightOperand = getUnparameterizedRegoMethod(OdrlAttribute.RIGHT_OPERAND, rightOperandType, ro);
                mappingResult.addImport(ro.regoPackage());
            } else if (rightOperandValue.get() instanceof String) {
                rightOperand = RegoString.quote(rightOperandValue.get());
            } else {
                rightOperand = rightOperandValue.get();
            }

            mappedConstraint = formatTemplate(OdrlAttribute.OPERATOR, operatorType, operatorMethod, leftOperand, rightOperand);
            regoPackages.add(operatorMethod.regoPackage());
        }

        List<String> additionalConstraints = constraint.keySet()
                .stream()
                .filter(constraintMapper::isConstraint)
                .toList();

        List<String> additionalMappedConstraints = new ArrayList<>();
        for (String additionalConstraint : additionalConstraints) {
            RegoMethod additionalConstraintRegoMethod = forContext(constraintMapper.getMethod(additionalConstraint));
            Optional<?> additionalConstraintValue = constraintMapper.getValue(additionalConstraint, constraint.get(additionalConstraint));
            if (additionalConstraintValue.isPresent()) {
                additionalMappedConstraints.add(formatTemplate(OdrlAttribute.CONSTRAINT, additionalConstraint,
                        additionalConstraintRegoMethod, additionalConstraintValue.get()));
            } else {
                additionalMappedConstraints.add(getUnparameterizedRegoMethod(OdrlAttribute.CONSTRAINT, additionalConstraint, additionalConstraintRegoMethod));
            }
            regoPackages.add(additionalConstraintRegoMethod.regoPackage());
        }

        if (additionalMappedConstraints.isEmpty()) {
            return new Constraint(mappedConstraint, regoPackages);
        } else {
            RegoMethod mappedConstraintMethod = forContext(constraintMapper.getMethod(type));
            StringJoiner constraintListStringJoiner = new StringJoiner(",");
            constraintListStringJoiner.add(mappedConstraint);
            additionalMappedConstraints.forEach(constraintListStringJoiner::add);
            String constraintsParameter = String.format("[%s]", constraintListStringJoiner);
            regoPackages.add(mappedConstraintMethod.regoPackage());
            return new Constraint(formatTemplate(OdrlAttribute.CONSTRAINT, type, mappedConstraintMethod, constraintsParameter),
                    regoPackages);
        }
    }

    /*
     * Get the id value from objects that could be either a plain string, containing the id or an object with the @id attribute.
     * Example:
     * "leftOperand": "dome-op:role"
     * "leftOperand": {
     *  "@id":"dome-op:role"
     * }
     */
    private String getStringOrByKey(Object theObject, String theKey) throws MappingException {
        if (theObject instanceof String value) {
            return value;
        }
        Map<String, Object> objectMap = convertToMap(theObject);
        if (objectMap.containsKey(theKey) && objectMap.get(theKey) instanceof String value) {
            return value;
        }
        throw new MappingException(String.format("Was not able to extract a valid %s.", theKey));
    }

    private boolean mapStringAssignee(String assigneeKey, Object theAssignee) throws MappingException {
        boolean result = false;
        var assigneeString = "";

        if (theAssignee instanceof String theString) {
            assigneeString = theString;
            result = true;
        } else {
            Map<String, Object> assigneeMap = convertToMap(theAssignee);
            verifyObject(assigneeMap);
            if (assigneeMap.containsKey(VALUE_KEY) && assigneeMap.get(VALUE_KEY) instanceof String theString) {
                assigneeString = theString;
                result = true;
            } else if (assigneeMap.containsKey(ID_KEY) && assigneeMap.get(ID_KEY) instanceof String theString) {
                assigneeString = theString;
                result = true;
            }
        }

        if (result) {
            NamespacedValue namespacedAssignee = null;
            var assigneeId = "";
            try {
                getFromConfig(OdrlAttribute.ASSIGNEE, getNamespaced(assigneeString));
                namespacedAssignee = getNamespaced(assigneeString);
            } catch (MappingException mappingException) {
                namespacedAssignee = getNamespaced(assigneeKey);
                assigneeId = assigneeString;
            }
            RegoMethod regoMethod = getFromConfig(OdrlAttribute.ASSIGNEE, namespacedAssignee);
            mappingResult.addImport(regoMethod.regoPackage());
            mappingResult.addRule(formatWithParameter(OdrlAttribute.ASSIGNEE, namespacedAssignee.toKey(), regoMethod, assigneeId));
        }

        return result;
    }

    private void mapStringTarget(NamespacedValue target, String targetId) throws MappingException {
        RegoMethod regoMethod = getFromConfig(OdrlAttribute.TARGET, target);
        mappingResult.addImport(regoMethod.regoPackage());
        // either the issuer or the concrete subject are ok
        mappingResult.addRule(formatWithParameter(OdrlAttribute.TARGET, target.toKey(), regoMethod, targetId));
    }

    private void mapAssigneeParty(String assigneeKey, Map<String, Object> theParty) throws MappingException {
        verifyObject(theParty);

        Optional<Object> optionalUid = Optional.ofNullable(theParty.get(ODRL_UID_KEY));
        if (optionalUid.isPresent() && optionalUid.get() instanceof String uid) {
            mapStringAssignee(assigneeKey, uid);
        } else {
            mappingResult.addFailure("The party does not contain a valid uid.");
        }
    }

    private void mapTargetAsset(NamespacedValue target, Map<String, Object> theAsset) throws MappingException {
        verifyObject(theAsset);
        Optional<Object> optionalUid = Optional.ofNullable(theAsset.get(ODRL_UID_KEY));
        if (optionalUid.isPresent() && optionalUid.get() instanceof String uid) {
            mapStringTarget(target, uid);
        } else {
            mappingResult.addFailure("The asset does not contain a valid uid.");
        }
    }


    private RegoMethod getFromConfig(OdrlAttribute odrlAttribute, NamespacedValue namespacedValue) throws MappingException {
        NamespacedMap namespacedMap = Optional.ofNullable(mappingConfiguration.get(odrlAttribute))
                .orElseThrow(() -> new MappingException((String.format("No mapping for `%s` configured", odrlAttribute))));
        RegoMap regoMap = Optional.ofNullable(namespacedMap.get(namespacedValue.namespace()))
                .orElseThrow(() -> new MappingException(String.format("No mapping for `%s:%s` configured", odrlAttribute, namespacedValue.namespace())));
        return Optional.ofNullable(regoMap.get(namespacedValue.value()))
                .map(this::forContext)
                .orElseThrow(() -> new MappingException(String.format("No mapping for `%s:%s:%s` configured", odrlAttribute, namespacedValue.namespace(), namespacedValue.value())));
    }

    /**
     * Resolves a configured mapping for the current evaluation context; {@code null} stays {@code null}.
     */
    private RegoMethod forContext(RegoMethod regoMethod) {
        return regoMethod == null ? null : regoMethod.forContext(evaluationContext);
    }

    private void mapAction(Object theAction) throws MappingException {
        String actionType = getStringOrByKey(theAction, ID_KEY);
        RegoMethod regoMethod = getFromConfig(OdrlAttribute.ACTION, getNamespaced(actionType));
        mappingResult.addImport(regoMethod.regoPackage());
        mappingResult.addRule(getUnparameterizedRegoMethod(OdrlAttribute.ACTION, actionType, regoMethod));
    }

    /**
     * Resolves the format parameter of a rego-method with a value taken from the policy.
     *
     * <p>The value is checked against the pattern the mapping declares, if any, and rendered as an escaped rego
     * string literal. Without the escaping a value could close the literal and have its remainder compiled as rego,
     * so every policy-provided string has to go through here.</p>
     *
     * @param odrlAttribute the attribute the mapping belongs to, used for the failure message
     * @param type          the namespaced type that was looked up, e.g. {@code http:jwtValue}
     * @param regoMethod    the mapping to resolve
     * @param parameter     the value the policy provides for the parameter
     * @return the resolved rego-method
     * @throws MappingException if the parameter does not match the pattern declared by the mapping
     */
    private String formatWithParameter(OdrlAttribute odrlAttribute, String type, RegoMethod regoMethod, String parameter) throws MappingException {
        if (!regoMethod.acceptsParameter(parameter)) {
            throw new MappingException(String.format(INVALID_PARAMETER_TEMPLATE, odrlAttribute.getValue(), type,
                    parameter, regoMethod.parameterPattern()));
        }
        return formatTemplate(odrlAttribute, type, regoMethod, RegoString.quote(parameter));
    }

    /**
     * Renders a mapping template. A template the arguments cannot fill (e.g. a missing format argument) fails the
     * mapping with the offending key instead of escaping as an unchecked {@link IllegalFormatException}.
     */
    private String formatTemplate(OdrlAttribute odrlAttribute, String type, RegoMethod regoMethod, Object... arguments) throws MappingException {
        try {
            return String.format(regoMethod.regoMethod(), arguments);
        } catch (IllegalFormatException e) {
            throw new MappingException(String.format(INVALID_TEMPLATE_TEMPLATE, regoMethod.regoMethod(),
                    odrlAttribute.getValue(), type, e.getMessage()), e);
        }
    }

    /**
     * Returns the rego-method of a mapping that is used without any parameter from the policy.
     *
     * <p>A rego-method configured with format parameters (e.g. {@code http_lo.body_value(helper.http_part.body, %s)})
     * requires the policy to provide a value for each of them. Without a value the template cannot be resolved, so the
     * mapping is failed here instead of emitting the unresolved template, which would produce rego that does not
     * compile.</p>
     *
     * @param odrlAttribute the attribute the mapping belongs to, used for the failure message
     * @param type          the namespaced type that was looked up, e.g. {@code http:bodyValue}
     * @param regoMethod    the mapping to be used without a parameter
     * @return the rego-method, if it does not declare any parameter
     * @throws MappingException if no mapping was found or the mapping requires a parameter
     */
    private String getUnparameterizedRegoMethod(OdrlAttribute odrlAttribute, String type, RegoMethod regoMethod) throws MappingException {
        if (regoMethod == null) {
            throw new MappingException(String.format(NO_MAPPING_TEMPLATE, odrlAttribute.getValue(), type));
        }
        if (regoMethod.isParameterized()) {
            throw new MappingException(String.format(MISSING_PARAMETER_TEMPLATE, odrlAttribute.getValue(), type, regoMethod.parameterCount(), type));
        }
        return regoMethod.regoMethod();
    }

    private boolean isNamespaced(String namespacedValue) {
        return namespacedValue.split(":").length == 2;
    }

    private NamespacedValue getNamespaced(String namespacedValue) throws MappingException {
        String[] splitted = namespacedValue.split(":");
        if (splitted.length != 2) {
            throw new MappingException(String.format("%s is not a namespaced value.", namespacedValue));
        }
        return new NamespacedValue(splitted[0], splitted[1]);
    }

    private record NamespacedValue(String namespace, String value) {

        /**
         * The namespaced key as it is written in the policy and the mapping configuration, e.g. {@code http:jwtValue}.
         */
        private String toKey() {
            return String.format("%s:%s", namespace, value);
        }
    }

    private record Constraint(String constraint, List<String> packagesToImport) {
    }

    private class TopLevelElements {
        private String targetKey;
        private Object target;
        private String assigneeKey;
        private Object assignee;
        private Object assigner;

        public TopLevelElements setTarget(String key, Object target) {
            this.targetKey = key;
            this.target = target;
            return this;
        }

        public TopLevelElements setAssignee(String key, Object assignee) {
            this.assigneeKey = key;
            this.assignee = assignee;
            return this;
        }

        public TopLevelElements setAssigner(Object assigner) {
            this.assigner = assigner;
            return this;
        }

        public Optional<String> getTargetKey() {
            return Optional.ofNullable(targetKey);
        }

        public Optional<Object> getTarget() {
            return Optional.ofNullable(target);
        }

        public Optional<String> getAssigneeKey() {
            return Optional.ofNullable(assigneeKey);
        }

        public Optional<Object> getAssignee() {
            return Optional.ofNullable(assignee);
        }

        public Optional<Object> getAssigner() {
            return Optional.ofNullable(assigner);
        }
    }
}
