package uk.gov.hmcts.opal.repository.extensions;

public interface CreditorAccountWriteOperations {

    long advanceVersionIfCurrent(Long accountId, long expectedVersion);
}
