package uk.gov.hmcts.opal.logging;

import uk.gov.hmcts.opal.event.ApplicantAccountAtAGlancePersonalDataEvent;

/** Boundary for an agreed asynchronous Consultation logging mapping; true means accepted for delivery. */
public interface ApplicantAccountAtAGlanceAudit {
    boolean record(ApplicantAccountAtAGlancePersonalDataEvent event);
}
