package com.novatech.cybertech.utils;

import com.novatech.cybertech.entities.enums.ReturnInspectionDecision;

import java.util.Locale;

/**
 * Deterministic rule of the simulated inspection ({@code AutoInspectReturnsTasklet}, see
 * {@code docs/returns.md}), like {@link TestCardPaymentUtils} for payments: a return whose
 * customer comment contains {@value #REFUSE_MARKER} (any case) is refused with
 * {@link #SIMULATED_REFUSAL_REASON}; any other return is accepted.
 */
public final class ReturnInspectionSimulationUtils {

    /** Put this in the return comment to have the simulated inspection refuse it. */
    public static final String REFUSE_MARKER = "#REFUSE";
    /** Refusal reason given by the simulated inspection. */
    public static final String SIMULATED_REFUSAL_REASON = "Article non conforme à l'inspection (simulation)";

    private ReturnInspectionSimulationUtils() {
    }

    /** The decision of the simulated inspection for a return with this customer comment ({@code null} allowed). */
    public static ReturnInspectionDecision decisionFor(final String comment) {
        return comment != null && comment.toUpperCase(Locale.ROOT).contains(REFUSE_MARKER)
                ? ReturnInspectionDecision.REFUSE
                : ReturnInspectionDecision.ACCEPT;
    }

    /** The refusal reason going with {@link #decisionFor}: {@code null} for an acceptance. */
    public static String refusalReasonFor(final ReturnInspectionDecision decision) {
        return decision == ReturnInspectionDecision.REFUSE ? SIMULATED_REFUSAL_REASON : null;
    }
}
