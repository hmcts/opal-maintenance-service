package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.annotation.Order;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import uk.gov.hmcts.opal.exception.ResourceConflictException;
import uk.gov.hmcts.opal.entity.DraftCasefileStatus;
import uk.gov.hmcts.opal.generated.model.CasefileType;
import uk.gov.hmcts.opal.generated.model.DraftCasefileReplaceRequest;
import uk.gov.hmcts.opal.generated.model.DraftCasefileUpdateRequest;
import uk.gov.hmcts.opal.service.messaging.DraftCasefileQueuePublisher;
import uk.gov.hmcts.opal.service.messaging.DraftCasefileQueueMessage;
import uk.gov.hmcts.opal.service.messaging.DraftCasefileQueueMessageValidator;
import uk.gov.hmcts.opal.validator.IfMatchValidator;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.authorisation.MaintenanceUserService;
import uk.gov.hmcts.opal.dto.DraftCasefileFilter;
import uk.gov.hmcts.opal.dto.VersionedResponse;
import uk.gov.hmcts.opal.entity.DraftCasefileEntity;
import uk.gov.hmcts.opal.event.DraftCasefileListPersonalDataEvent;
import uk.gov.hmcts.opal.event.DraftCasefilePersonalDataEvent.Operation;
import uk.gov.hmcts.opal.event.DraftCasefilePersonalDataEvent.ParticipantCategory;
import uk.gov.hmcts.opal.event.DraftCasefilePersonalDataEvent;
import uk.gov.hmcts.opal.generated.model.DraftCasefileAddRequest;
import uk.gov.hmcts.opal.generated.model.DraftCasefileAddResponse;
import uk.gov.hmcts.opal.generated.model.DraftCasefileGetResponse;
import uk.gov.hmcts.opal.generated.model.DraftCasefileListResponse;
import uk.gov.hmcts.opal.generated.model.DraftCasefileLifecycleStatus;
import uk.gov.hmcts.opal.generated.model.DraftCasefileSummary;
import uk.gov.hmcts.opal.logging.DraftCasefileParticipantCategoryResolver;
import uk.gov.hmcts.opal.mapper.DraftCasefileAddResponseMapper;
import uk.gov.hmcts.opal.mapper.DraftCasefileGetMapper;
import uk.gov.hmcts.opal.mapper.DraftCasefileMapper;
import uk.gov.hmcts.opal.mapper.DraftCasefileSummaryMapper;
import uk.gov.hmcts.opal.repository.DraftCasefileRepository;
import uk.gov.hmcts.opal.repository.DraftCasefileSummaryProjection;
import uk.gov.hmcts.opal.validator.DraftCasefileValidator;
import uk.gov.hmcts.opal.validator.DraftCasefileQueryValidator;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.CHECK_VALIDATE_DRAFT_CASEFILES;
import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.CREATE_MANAGE_DRAFT_CASEFILES;

@Service
@RequiredArgsConstructor
@Slf4j(topic = "opal.DraftCasefileService")
public class DraftCasefileService {

    private final MaintenanceUserService maintenanceUserService;
    private final DraftCasefileValidator validator;
    private final DraftCasefileQueryValidator queryValidator;
    private final IfMatchValidator ifMatchValidator;
    private final DraftCasefileRepository repository;
    private final DraftCasefileMapper mapper;
    private final DraftCasefileUpdater updater;
    private final DraftCasefileAddResponseMapper addResponseMapper;
    private final DraftCasefileGetMapper getMapper;
    private final DraftCasefileSummaryMapper summaryMapper;
    private final DraftCasefileParticipantCategoryResolver participantCategoryResolver;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;
    private final DraftCasefileQueuePublisher queuePublisher;
    private final DraftCasefileQueueMessageValidator queueMessageValidator;

    @Transactional
    public VersionedResponse<DraftCasefileAddResponse> addDraftCasefile(DraftCasefileAddRequest request) {
        MaintenanceUser user = maintenanceUserService.requireAuthorisedUser(
            request.getBusinessUnitId(), CREATE_MANAGE_DRAFT_CASEFILES);
        validator.validate(request);
        Instant submittedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        DraftCasefileEntity entity = repository.saveAndFlush(mapper.toEntity(request, user, submittedAt));
        DraftCasefileAddResponse response = addResponseMapper.toResponse(entity);
        eventPublisher.publishEvent(new DraftCasefilePersonalDataEvent(Operation.SUBMISSION,
            entity.getDraftCasefileId(), user.userId(), user.ipAddress(), submittedAt,
            participantCategoryResolver.resolve(request.getCasefile())));
        return new VersionedResponse<>(response, entity.getVersionNumber());
    }

    @Transactional
    public VersionedResponse<DraftCasefileGetResponse> replaceDraftCasefile(
        Long id, DraftCasefileReplaceRequest request, String ifMatch
    ) {
        final long expectedVersion = ifMatchValidator.parseIfMatch(ifMatch);
        DraftCasefileEntity existing = repository.findById(id)
            .orElseThrow(() -> new EntityNotFoundException("Draft Casefile not found"));
        final MaintenanceUser user = maintenanceUserService.requireAuthorisedUser(
            existing.getBusinessUnitId(), CREATE_MANAGE_DRAFT_CASEFILES);
        if (!existing.getBusinessUnitId().equals(request.getBusinessUnitId())) {
            throw new ResourceConflictException("Business unit must match the draft casefile's business unit");
        }
        if (existing.getCasefileStatus() != DraftCasefileStatus.REJECTED) {
            throw new ResourceConflictException("Only a rejected Draft Casefile can be replaced");
        }
        if (existing.getVersionNumber() == null) {
            throw new IllegalStateException("Stored Draft Casefile version is unavailable");
        }
        if (existing.getVersionNumber() != expectedVersion) {
            throw new ObjectOptimisticLockingFailureException(DraftCasefileEntity.class, id);
        }
        validator.validate(existing.getBusinessUnitId(), CasefileType.fromValue(existing.getCasefileType()),
            request.getCasefile());
        Instant resubmittedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        DraftCasefileEntity saved = repository.saveAndFlush(
            updater.applyResubmission(existing, request, user, resubmittedAt));
        DraftCasefileGetResponse response = getMapper.toResponse(saved);
        eventPublisher.publishEvent(new DraftCasefilePersonalDataEvent(Operation.RESUBMISSION,
            saved.getDraftCasefileId(), user.userId(), user.ipAddress(), resubmittedAt,
            participantCategoryResolver.resolve(request.getCasefile())));
        return new VersionedResponse<>(response, saved.getVersionNumber());
    }

    @Transactional
    public VersionedResponse<DraftCasefileGetResponse> updateDraftCasefile(
        Long id, DraftCasefileUpdateRequest request, String ifMatch
    ) {
        final long expectedVersion = ifMatchValidator.parseIfMatch(ifMatch);
        DraftCasefileEntity existing = repository.findById(id)
            .orElseThrow(() -> new EntityNotFoundException("Draft Casefile not found"));
        MaintenanceUser user = maintenanceUserService.requireAuthorisedUser(
            existing.getBusinessUnitId(), CHECK_VALIDATE_DRAFT_CASEFILES);
        if (user.businessUnitUserId().equals(existing.getSubmittedBy())) {
            throw new AccessDeniedException("A Draft Casefile must be checked by a different user");
        }
        if (!existing.getBusinessUnitId().equals(request.getBusinessUnitId())) {
            throw new ResourceConflictException("Business unit must match the draft casefile's business unit");
        }
        if (existing.getCasefileStatus() != DraftCasefileStatus.SUBMITTED
            && existing.getCasefileStatus() != DraftCasefileStatus.RESUBMITTED) {
            throw new ResourceConflictException("Only a submitted or resubmitted Draft Casefile can be checked");
        }
        if (existing.getVersionNumber() == null) {
            throw new IllegalStateException("Stored Draft Casefile version is unavailable");
        }
        if (existing.getVersionNumber() != expectedVersion) {
            throw new ObjectOptimisticLockingFailureException(DraftCasefileEntity.class, id);
        }
        Instant decidedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        DraftCasefileEntity saved = repository.saveAndFlush(updater.applyDecision(existing, request, user, decidedAt));
        DraftCasefileGetResponse response = getMapper.toResponse(saved);
        Operation operation = switch (request.getCasefileStatus()) {
            case PUBLISHING_PENDING -> Operation.APPROVAL;
            case REJECTED -> Operation.REJECTION;
            case DELETED -> Operation.DELETION;
        };
        DraftCasefilePersonalDataEvent event = new DraftCasefilePersonalDataEvent(
            operation, id, user.userId(), user.ipAddress(), decidedAt,
            participantCategoryResolver.resolveDecision(response.getCasefile()));
        if (saved.getCasefileStatus() == DraftCasefileStatus.PUBLISHING_PENDING) {
            DraftCasefileQueueMessage message =
                new DraftCasefileQueueMessage(id, user.userId(), user.ipAddress(), decidedAt.toString());
            queueMessageValidator.validateAuditContext(message);
            eventPublisher.publishEvent(message);
        }
        eventPublisher.publishEvent(event);
        return new VersionedResponse<>(response, saved.getVersionNumber());
    }

    // Send the publication message only after the audit listener has completed.
    @Order(1)
    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT, fallbackExecution = false)
    public void publishApprovedDraft(DraftCasefileQueueMessage message) {
        queuePublisher.publish(message);
    }

    @Transactional(readOnly = true)
    public VersionedResponse<DraftCasefileGetResponse> getDraftCasefile(Long id) {
        DraftCasefileEntity entity = repository.findById(id)
            .orElseThrow(() -> new EntityNotFoundException("Draft Casefile not found"));
        MaintenanceUser user = maintenanceUserService.requireAuthorisedUser(
            entity.getBusinessUnitId(), CREATE_MANAGE_DRAFT_CASEFILES, CHECK_VALIDATE_DRAFT_CASEFILES);
        DraftCasefileGetResponse response = getMapper.toResponse(entity);
        if (entity.getVersionNumber() == null) {
            throw new IllegalStateException("Stored Draft Casefile version is unavailable");
        }
        VersionedResponse<DraftCasefileGetResponse> versionedResponse =
            new VersionedResponse<>(response, entity.getVersionNumber());
        eventPublisher.publishEvent(new DraftCasefilePersonalDataEvent(Operation.VIEW,
            entity.getDraftCasefileId(), user.userId(), user.ipAddress(), clock.instant(),
            participantCategoryResolver.resolve(response.getCasefile())));
        return versionedResponse;
    }

    @Transactional(readOnly = true)
    public DraftCasefileListResponse listDraftCasefiles(
        Short businessUnitId, String submittedBy, String notSubmittedBy,
        List<DraftCasefileLifecycleStatus> casefileStatus, LocalDate casefileStatusFromDate,
        LocalDate casefileStatusToDate, String restrict
    ) {
        DraftCasefileFilter filter = queryValidator.validate(businessUnitId, submittedBy, notSubmittedBy,
            casefileStatus, casefileStatusFromDate, casefileStatusToDate, restrict);
        MaintenanceUser user = maintenanceUserService.requireAuthorisedUser(filter.businessUnitId(),
            CREATE_MANAGE_DRAFT_CASEFILES, CHECK_VALIDATE_DRAFT_CASEFILES);
        if ("counts".equals(restrict)) {
            long count = repository.countMatching(filter);
            log.debug(":listDraftCasefiles: businessUnitId={}, countsOnly=true, count={}",
                filter.businessUnitId(), count);
            return new DraftCasefileListResponse().count(count);
        }
        List<DraftCasefileSummaryProjection> rows = repository.findSummaries(filter);
        List<DraftCasefileSummary> summaries = rows.stream().map(summaryMapper::toSummary).toList();
        DraftCasefileListResponse response = new DraftCasefileListResponse()
            .count((long) summaries.size()).summaries(summaries);
        if (!rows.isEmpty()) {
            eventPublisher.publishEvent(listAccessEvent(user, summaries));
        }
        log.debug(":listDraftCasefiles: businessUnitId={}, countsOnly=false, count={}",
            filter.businessUnitId(), summaries.size());
        return response;
    }

    private DraftCasefileListPersonalDataEvent listAccessEvent(
        MaintenanceUser user, List<DraftCasefileSummary> summaries
    ) {
        Map<ParticipantCategory, Set<Long>> grouped = new EnumMap<>(ParticipantCategory.class);
        for (DraftCasefileSummary summary : summaries) {
            Set<ParticipantCategory> categories =
                participantCategoryResolver.resolveSummary(summary.getCasefileSnapshot());
            for (ParticipantCategory category : categories) {
                grouped.computeIfAbsent(category, unused -> new LinkedHashSet<>()).add(summary.getDraftCasefileId());
            }
        }
        Map<ParticipantCategory, List<Long>> identifiers = new EnumMap<>(ParticipantCategory.class);
        grouped.forEach((category, ids) -> identifiers.put(category, List.copyOf(ids)));
        return new DraftCasefileListPersonalDataEvent(user.userId(), user.ipAddress(), clock.instant(), identifiers);
    }
}
