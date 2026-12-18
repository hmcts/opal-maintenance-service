package uk.gov.hmcts.opal.service;

import uk.gov.hmcts.opal.repository.RespondentAccountPartyProjection;

import java.util.List;

/** Keeps the loaded projection values while managed entities are amended later in the transaction. */
public record RespondentAccountPartyWriteState(List<RespondentAccountPartyProjection> rows) {
    public RespondentAccountPartyWriteState {
        rows = List.copyOf(rows);
    }

    public RespondentAccountPartyProjection details() {
        return rows.getFirst();
    }

    public List<RespondentAccountPartyProjection> aliases() {
        return rows.stream().filter(row -> row.getAliasId() != null).toList();
    }
}
