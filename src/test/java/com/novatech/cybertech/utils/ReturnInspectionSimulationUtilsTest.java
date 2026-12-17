package com.novatech.cybertech.utils;

import com.novatech.cybertech.entities.enums.ReturnInspectionDecision;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class ReturnInspectionSimulationUtilsTest {

    @ParameterizedTest
    @ValueSource(strings = {"#REFUSE", "#refuse colis abime", "scratched #Refuse please"})
    void refuseMarker_anyCase_refusesWithTheSimulatedReason(final String comment) {
        final ReturnInspectionDecision decision = ReturnInspectionSimulationUtils.decisionFor(comment);

        assertThat(decision).isEqualTo(ReturnInspectionDecision.REFUSE);
        assertThat(ReturnInspectionSimulationUtils.refusalReasonFor(decision))
                .isEqualTo("Article non conforme à l'inspection (simulation)");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"changed my mind", "REFUSE", "# REFUSE"})
    void anyOtherComment_accepts(final String comment) {
        final ReturnInspectionDecision decision = ReturnInspectionSimulationUtils.decisionFor(comment);

        assertThat(decision).isEqualTo(ReturnInspectionDecision.ACCEPT);
        assertThat(ReturnInspectionSimulationUtils.refusalReasonFor(decision)).isNull();
    }
}
