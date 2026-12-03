package cz.cyberrange.platform.training.service.facade;

import cz.cyberrange.platform.training.api.dto.UserRefDTO;
import cz.cyberrange.platform.training.api.dto.archive.QuestionAnswerArchiveDTO;
import cz.cyberrange.platform.training.api.dto.archive.QuestionAnswersDetailsDTO;
import cz.cyberrange.platform.training.api.dto.archive.QuestionEMIAnswer;
import cz.cyberrange.platform.training.api.dto.archive.TrainingInstanceArchiveDTO;
import cz.cyberrange.platform.training.api.dto.archive.TrainingRunArchiveDTO;
import cz.cyberrange.platform.training.api.dto.attachment.TrainingMaterialDTO;
import cz.cyberrange.platform.training.api.dto.event.CommandEventDTO;
import cz.cyberrange.platform.training.api.dto.export.AbstractLevelExportDTO;
import cz.cyberrange.platform.training.api.dto.export.ExportTrainingDefinitionAndLevelsDTO;
import cz.cyberrange.platform.training.api.dto.export.FileToReturnDTO;
import cz.cyberrange.platform.training.api.dto.imports.ImportTrainingDefinitionDTO;
import cz.cyberrange.platform.training.api.dto.scorereport.TrainingInstanceScoreReportDTO;
import cz.cyberrange.platform.training.api.dto.trainingdefinition.TrainingDefinitionWithLevelsDTO;
import cz.cyberrange.platform.training.api.exceptions.BadRequestException;
import cz.cyberrange.platform.training.api.exceptions.InternalServerErrorException;
import cz.cyberrange.platform.training.api.exceptions.UnprocessableEntityException;
import cz.cyberrange.platform.training.api.responses.SandboxDefinitionInfo;
import cz.cyberrange.platform.training.opensearch.events.commands.model.TrainingCommand;
import cz.cyberrange.platform.training.opensearch.events.commands.query.CommandEventsService;
import cz.cyberrange.platform.training.opensearch.events.training.model.AbstractAuditPOJO;
import cz.cyberrange.platform.training.opensearch.events.training.model.LevelStarted;
import cz.cyberrange.platform.training.opensearch.events.training.query.TrainingEventsService;
import cz.cyberrange.platform.training.persistence.model.AbstractLevel;
import cz.cyberrange.platform.training.persistence.model.TrainingDefinition;
import cz.cyberrange.platform.training.persistence.model.TrainingInstance;
import cz.cyberrange.platform.training.persistence.model.TrainingRun;
import cz.cyberrange.platform.training.persistence.model.UserRef;
import cz.cyberrange.platform.training.persistence.model.enums.QuestionType;
import cz.cyberrange.platform.training.persistence.model.enums.TDState;
import cz.cyberrange.platform.training.persistence.model.question.Question;
import cz.cyberrange.platform.training.persistence.model.question.QuestionAnswer;
import cz.cyberrange.platform.training.service.annotations.security.IsDesignerOrAdmin;
import cz.cyberrange.platform.training.service.annotations.transactions.TransactionalRO;
import cz.cyberrange.platform.training.service.annotations.transactions.TransactionalWO;
import cz.cyberrange.platform.training.service.export.ExportFormat;
import cz.cyberrange.platform.training.service.mapping.mapstruct.EventMapper;
import cz.cyberrange.platform.training.service.mapping.mapstruct.ExportImportMapper;
import cz.cyberrange.platform.training.service.mapping.mapstruct.LevelMapper;
import cz.cyberrange.platform.training.service.mapping.mapstruct.TrainingDefinitionMapper;
import cz.cyberrange.platform.training.service.services.ExportImportService;
import cz.cyberrange.platform.training.service.services.TrainingDefinitionService;
import cz.cyberrange.platform.training.service.services.UserService;
import cz.cyberrange.platform.training.service.services.api.SandboxApiService;
import cz.cyberrange.platform.training.service.services.attachment.DefinitionArchive;
import cz.cyberrange.platform.training.service.services.attachment.DefinitionArchiveReader;
import cz.cyberrange.platform.training.service.services.attachment.DefinitionArchiveWriter;
import cz.cyberrange.platform.training.service.services.attachment.DefinitionAttachmentReader;
import cz.cyberrange.platform.training.service.services.attachment.DefinitionAttachmentService;
import cz.cyberrange.platform.training.service.services.attachment.ExportedAttachment;
import cz.cyberrange.platform.training.service.services.attachment.SuppliedAttachment;
import cz.cyberrange.platform.training.service.services.score.ScoreReportService;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Moves training content across the service boundary: a definition out as a JSON or YAML file and
 * back in as a new definition, an instance out as a zip archive of its runs, events, commands and
 * answers, and an instance's participant standings out as a score report
 */
@Service
@Transactional
public class ExportImportFacade {

  private static final String LOGS_FOLDER = "logs";
  private static final String EVENTS_FOLDER = "training_events";
  private static final String RUNS_FOLDER = "training_runs";
  private static final String ASSESSMENTS_ANSWERS_FOLDER = "assessments_answers";

  private final ExportImportService exportImportService;
  private final TrainingDefinitionService trainingDefinitionService;
  private final SandboxApiService sandboxApiService;
  private final UserService userService;
  private final ExportImportMapper exportImportMapper;
  private final LevelMapper levelMapper;
  private final TrainingDefinitionMapper trainingDefinitionMapper;
  private final ObjectMapper objectMapper;
  private final CommandEventsService commandEventsService;
  private final TrainingEventsService trainingEventsService;
  private final EventMapper eventMapper;
  private final ScoreReportService scoreReportService;
  private final DefinitionAttachmentReader definitionAttachmentReader;
  private final DefinitionAttachmentService definitionAttachmentService;
  private final DefinitionArchiveWriter definitionArchiveWriter;
  private final DefinitionArchiveReader definitionArchiveReader;

  @Autowired
  public ExportImportFacade(
      ExportImportService exportImportService,
      TrainingDefinitionService trainingDefinitionService,
      SandboxApiService sandboxApiService,
      UserService userService,
      ExportImportMapper exportImportMapper,
      LevelMapper levelMapper,
      TrainingDefinitionMapper trainingDefinitionMapper,
      ObjectMapper objectMapper,
      CommandEventsService commandEventsService,
      TrainingEventsService trainingEventsService,
      EventMapper eventMapper,
      ScoreReportService scoreReportService,
      DefinitionAttachmentReader definitionAttachmentReader,
      DefinitionAttachmentService definitionAttachmentService,
      DefinitionArchiveWriter definitionArchiveWriter,
      DefinitionArchiveReader definitionArchiveReader) {
    this.exportImportService = exportImportService;
    this.trainingDefinitionService = trainingDefinitionService;
    this.sandboxApiService = sandboxApiService;
    this.userService = userService;
    this.exportImportMapper = exportImportMapper;
    this.levelMapper = levelMapper;
    this.trainingDefinitionMapper = trainingDefinitionMapper;
    this.objectMapper = objectMapper;
    this.commandEventsService = commandEventsService;
    this.trainingEventsService = trainingEventsService;
    this.eventMapper = eventMapper;
    this.scoreReportService = scoreReportService;
    this.definitionAttachmentReader = definitionAttachmentReader;
    this.definitionAttachmentService = definitionAttachmentService;
    this.definitionArchiveWriter = definitionArchiveWriter;
    this.definitionArchiveReader = definitionArchiveReader;
  }

  /**
   * Serializes the given training definition together with its levels, in level order, into a
   * single document in {@code format}. A definition that links no attachment is returned as that
   * document, titled after the definition or left untitled when it carries no title. A definition
   * that links attachments is returned as a ZIP archive holding the document, the attachment
   * metadata and the attachment files, titled after the definition cleaned for file names.
   *
   * @param trainingDefinitionId id of the definition to export
   * @param format the format the document is written in
   * @return the file's bytes, title and whether it is an archive, {@link FileToReturnDTO}
   * @throws cz.cyberrange.platform.training.api.exceptions.EntityNotFoundException when no
   *     definition carries that id
   * @throws InternalServerErrorException when the definition cannot be serialized
   */
  @PreAuthorize(
      "hasAuthority(T(cz.cyberrange.platform.training.service.enums.RoleTypeSecurity).ROLE_TRAINING_ADMINISTRATOR)"
          + "or @securityService.isDesignerOfGivenTrainingDefinition(#trainingDefinitionId)")
  @TransactionalRO
  public FileToReturnDTO dbExport(Long trainingDefinitionId, ExportFormat format) {
    TrainingDefinition td = exportImportService.findById(trainingDefinitionId);
    ExportTrainingDefinitionAndLevelsDTO dbExport = mapToExportWithContent(td);
    List<ExportedAttachment> attachments =
        definitionAttachmentReader.readAllForExport(trainingDefinitionId);
    try {
      byte[] document = format.writeDocument(dbExport);
      FileToReturnDTO fileToReturnDTO = new FileToReturnDTO();
      if (attachments.isEmpty()) {
        fileToReturnDTO.setContent(document);
        fileToReturnDTO.setTitle(dbExport.getTitle() != null ? dbExport.getTitle() : "");
        return fileToReturnDTO;
      }
      String archiveName = definitionArchiveWriter.archiveNameOf(dbExport.getTitle());
      fileToReturnDTO.setContent(
          definitionArchiveWriter.write(archiveName, format, document, attachments));
      fileToReturnDTO.setTitle(archiveName);
      fileToReturnDTO.setArchive(true);
      return fileToReturnDTO;
    } catch (JacksonException ex) {
      throw new InternalServerErrorException(ex);
    }
  }

  /**
   * Maps a definition to its exported shape with its levels in level order.
   *
   * @param trainingDefinition the definition being exported
   * @return its exported shape
   */
  private ExportTrainingDefinitionAndLevelsDTO mapToExportWithContent(
      TrainingDefinition trainingDefinition) {
    ExportTrainingDefinitionAndLevelsDTO exported = exportImportMapper.mapToDTO(trainingDefinition);
    exported.setLevels(mapAbstractLevelToAbstractLevelDTO(trainingDefinition.getId()));
    return exported;
  }

  /**
   * Collects the exported shape of every level of the given training definition, in level order.
   *
   * @param trainingDefinitionId id of the definition whose levels are exported
   * @return its levels' exported shapes, empty when it holds none
   */
  private List<AbstractLevelExportDTO> mapAbstractLevelToAbstractLevelDTO(
      Long trainingDefinitionId) {
    List<AbstractLevelExportDTO> abstractLevelExportDTOs = new ArrayList<>();
    List<AbstractLevel> abstractLevels =
        trainingDefinitionService.findAllLevelsFromDefinition(trainingDefinitionId);
    abstractLevels.forEach(level -> abstractLevelExportDTOs.add(levelMapper.mapToExportDTO(level)));
    return abstractLevelExportDTOs;
  }

  /**
   * Creates a new training definition from a submitted one together with its levels in the order
   * given, through the same level writing as a definition created over the API. The new definition
   * starts out unreleased and takes its estimated duration from the sum of its levels'. A blank
   * answer or answer variable name of a training level counts as absent. The submitted definition
   * carries no files, so its level content may not reference any unless unresolved references are
   * kept.
   *
   * @param importTrainingDefinitionDTO the definition to create, levels included
   * @param keepUnresolvedReferences whether level content may reference a file the import does not
   *     hold, which then stays referenced without a link
   * @return the created definition with its levels, {@link TrainingDefinitionWithLevelsDTO}
   * @throws UnprocessableEntityException when a training level's hint penalties exceed its maximum
   *     score
   * @throws BadRequestException when a training level's answer configuration is inconsistent, a
   *     statement of a test assessment names no correct option, or level content references a file
   */
  @IsDesignerOrAdmin
  @TransactionalWO
  public TrainingDefinitionWithLevelsDTO dbImport(
      ImportTrainingDefinitionDTO importTrainingDefinitionDTO, boolean keepUnresolvedReferences) {
    return importWithFiles(importTrainingDefinitionDTO, List.of(), keepUnresolvedReferences);
  }

  /**
   * Creates a new training definition from an exported ZIP archive, linking the attachment files
   * the archive holds, otherwise as {@link #dbImport(ImportTrainingDefinitionDTO)} does.
   *
   * @param archive the ZIP bytes
   * @param keepUnresolvedReferences whether level content may reference a file the archive does not
   *     hold, which then stays referenced without a link
   * @return the created definition with its levels, {@link TrainingDefinitionWithLevelsDTO}
   * @throws BadRequestException when the archive breaks its layout, its metadata is invalid, or
   *     level content references a file the archive does not hold and unresolved references are not
   *     kept
   * @throws cz.cyberrange.platform.training.api.exceptions.PayloadTooLargeException when the
   *     unpacked archive or its linked files exceed the attachment budget of a definition
   */
  @IsDesignerOrAdmin
  @TransactionalWO
  public TrainingDefinitionWithLevelsDTO dbImportArchive(
      byte[] archive, boolean keepUnresolvedReferences) {
    DefinitionArchive definitionArchive = definitionArchiveReader.read(archive);
    return importWithFiles(
        definitionArchive.definition(), definitionArchive.attachments(), keepUnresolvedReferences);
  }

  private TrainingDefinitionWithLevelsDTO importWithFiles(
      ImportTrainingDefinitionDTO importTrainingDefinitionDTO,
      List<SuppliedAttachment> suppliedFiles,
      boolean keepUnresolvedReferences) {
    TrainingDefinition newDefinition = exportImportMapper.mapToEntity(importTrainingDefinitionDTO);
    newDefinition.setState(TDState.UNRELEASED);
    List<AbstractLevel> levels =
        importTrainingDefinitionDTO.getLevels().stream()
            .map(levelMapper::mapImportToEntity)
            .collect(Collectors.toList());
    definitionAttachmentService.requireReferencesSupplied(
        levels, suppliedFiles, keepUnresolvedReferences);
    TrainingDefinition newTrainingDefinition =
        trainingDefinitionService.create(newDefinition, levels);
    definitionAttachmentService.synchronizeLinks(
        newTrainingDefinition, materialsOf(suppliedFiles), suppliedFiles, keepUnresolvedReferences);
    TrainingDefinitionWithLevelsDTO importedDefinition =
        trainingDefinitionMapper.mapToDTOWithLevels(
            newTrainingDefinition,
            levels.stream().map(levelMapper::mapToDTO).collect(Collectors.toList()));
    importedDefinition.setCanBeArchived(true);
    return importedDefinition;
  }

  private List<TrainingMaterialDTO> materialsOf(List<SuppliedAttachment> suppliedFiles) {
    return suppliedFiles.stream()
        .map(file -> new TrainingMaterialDTO(file.hash(), file.fileName()))
        .toList();
  }

  /**
   * Reports the standing of every participant of a training instance, with per-level scores and
   * activity counts derived from the audit events of their runs.
   *
   * @param trainingInstanceId id of the training instance
   * @return the report of the instance, {@link TrainingInstanceScoreReportDTO}
   */
  @PreAuthorize(
      "hasAuthority(T(cz.cyberrange.platform.training.service.enums.RoleTypeSecurity).ROLE_TRAINING_ADMINISTRATOR)"
          + "or @securityService.isOrganizerOfGivenTrainingInstance(#trainingInstanceId)")
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  public TrainingInstanceScoreReportDTO exportUserScoreFromTrainingInstance(
      Long trainingInstanceId) {
    Set<Long> participantRefIds = scoreReportService.findParticipantRefIds(trainingInstanceId);
    return scoreReportService.createReport(
        trainingInstanceId, resolveParticipants(participantRefIds), System.currentTimeMillis());
  }

  /**
   * Resolves trainees in a single call to the user management service. Deliberately called outside
   * any database transaction, so that the external round trip does not hold a connection open.
   *
   * @param participantRefIds user reference ids of the trainees to resolve
   * @return participant keyed by user reference id, omitting those the service did not return
   */
  private Map<Long, UserRefDTO> resolveParticipants(Set<Long> participantRefIds) {
    if (participantRefIds.isEmpty()) {
      return Map.of();
    }
    return userService.getUsersRefDTOByGivenUserIds(List.copyOf(participantRefIds)).stream()
        .collect(
            Collectors.toMap(
                UserRefDTO::getUserRefId, participant -> participant, (first, duplicate) -> first));
  }

  /**
   * Assembles a zip archive of the given training instance, holding the instance itself, the
   * training definition it runs, one entry per training run with that run's audit events, console
   * commands and assessment answers broken out per level, and the sandbox definition behind its
   * pool, each entry written in {@code format}. The archive is titled after the instance.
   *
   * @param trainingInstanceId id of the instance to archive
   * @param format the format the archive's entries are written in
   * @return the zip archive's bytes and title, {@link FileToReturnDTO}
   * @throws cz.cyberrange.platform.training.api.exceptions.EntityNotFoundException when no instance
   *     carries that id
   * @throws InternalServerErrorException when an entry cannot be written to the archive
   */
  @PreAuthorize(
      "hasAuthority(T(cz.cyberrange.platform.training.service.enums.RoleTypeSecurity).ROLE_TRAINING_ADMINISTRATOR)"
          + "or @securityService.isOrganizerOfGivenTrainingInstance(#trainingInstanceId)")
  @TransactionalRO
  public FileToReturnDTO archiveTrainingInstance(Long trainingInstanceId, ExportFormat format) {
    try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ZipOutputStream zos = new ZipOutputStream(baos)) {
      TrainingInstance trainingInstance = exportImportService.findInstanceById(trainingInstanceId);

      TrainingInstanceArchiveDTO archivedInstance = exportImportMapper.mapToDTO(trainingInstance);
      archivedInstance.setDefinitionId(trainingInstance.getTrainingDefinition().getId());
      Set<Long> organizersRefIds =
          trainingInstance.getOrganizers().stream()
              .map(UserRef::getUserRefId)
              .collect(Collectors.toSet());
      archivedInstance.setOrganizersRefIds(new HashSet<>(organizersRefIds));

      writeTrainingInstanceGeneralInfo(zos, format, trainingInstance.getId(), archivedInstance);
      writeTrainingDefinitionInfo(zos, format, trainingInstance);
      writeTrainingRunsInfo(zos, format, trainingInstance);
      writeSandboxDefinitionInfo(zos, format, trainingInstance);

      zos.closeEntry();
      zos.close();
      FileToReturnDTO fileToReturnDTO = new FileToReturnDTO();
      fileToReturnDTO.setContent(baos.toByteArray());
      fileToReturnDTO.setTitle(trainingInstance.getTitle());
      return fileToReturnDTO;
    } catch (IOException ex) {
      throw new InternalServerErrorException(
          "The .zip file was not created since there were some processing error.", ex);
    }
  }

  /**
   * Writes the archived instance as a single entry named after the instance's id.
   *
   * @param zos the archive being assembled
   * @param format the format the entries are written in
   * @param trainingInstanceId id of the instance, used to name the entry
   * @param archivedInstance the instance's archived shape
   * @throws IOException when the entry cannot be written
   */
  private void writeTrainingInstanceGeneralInfo(
      ZipOutputStream zos,
      ExportFormat format,
      Long trainingInstanceId,
      TrainingInstanceArchiveDTO archivedInstance)
      throws IOException {
    ZipEntry instanceEntry =
        new ZipEntry("training_instance-id" + trainingInstanceId + format.getFileExtension());
    zos.putNextEntry(instanceEntry);
    zos.write(format.writeDocument(archivedInstance));
  }

  /**
   * Writes an entry per training run of the instance, each holding the run itself, followed by that
   * run's assessment answers. A run that recorded audit events also gets those events, the same
   * events split per level, the console commands of its sandbox and those commands split per level;
   * a run that recorded none contributes only its own entry and its answers. The answer tallies
   * accumulated across every run are written last, as one entry per assessment.
   *
   * @param zos the archive being assembled
   * @param format the format the entries are written in
   * @param trainingInstance the instance whose runs are archived
   * @throws IOException when an entry cannot be written
   */
  private void writeTrainingRunsInfo(
      ZipOutputStream zos, ExportFormat format, TrainingInstance trainingInstance)
      throws IOException {
    Set<TrainingRun> runs = exportImportService.findRunsByInstanceId(trainingInstance.getId());
    Map<Long, Map<Long, QuestionAnswersDetailsDTO>> assessmentsDetails = new HashMap<>();
    for (TrainingRun run : runs) {
      TrainingRunArchiveDTO archivedRun = exportImportMapper.mapToArchiveDTO(run);
      archivedRun.setInstanceId(trainingInstance.getId());
      archivedRun.setParticipantRefId(run.getParticipantRef().getUserRefId());
      ZipEntry runEntry =
          new ZipEntry(RUNS_FOLDER + "/training_run-id" + run.getId() + format.getFileExtension());
      zos.putNextEntry(runEntry);
      zos.write(format.writeDocument(archivedRun));

      writeQuestionsAnswers(zos, format, run, assessmentsDetails);
      List<AbstractAuditPOJO> events =
          trainingEventsService.findAllEventsFromTrainingRun(run.getId());
      if (events.isEmpty()) {
        continue;
      }
      Map<Long, Long> levelStartTimestampMapping =
          writeEventsAndGetLevelStartTimestampMapping(zos, format, run, events);
      writeEventsByLevels(zos, format, run, events);

      long windowEndMillis = consoleCommandWindowEndMillis(trainingInstance, run, runs);
      List<CommandEventDTO> consoleCommands = getConsoleCommands(run, windowEndMillis);
      String sandboxId =
          events.get(0).getSandboxId() == null
              ? run.getParticipantRef().getUserRefId().toString()
              : events.get(0).getSandboxId();
      writeConsoleCommands(zos, format, run, sandboxId, consoleCommands);
      writeConsoleCommandsDetails(
          zos, format, run, sandboxId, levelStartTimestampMapping, windowEndMillis);
    }
    writeAssessmentsDetails(zos, format, assessmentsDetails);
  }

  /**
   * Collects the console commands recorded for the run's sandbox from the run's start to the end of
   * the run's console command window.
   *
   * @param run the run whose sandbox is queried
   * @param windowEndMillis the end of the run's console command window in epoch ms, inclusive
   * @return the run's console commands, oldest first
   */
  private List<CommandEventDTO> getConsoleCommands(TrainingRun run, long windowEndMillis) {
    return getConsoleCommandsWithinTimeRange(
        sandboxOf(run), toEpochMillis(run.getStartTime()), windowEndMillis);
  }

  /**
   * The sandbox the run holds, or the one it held previously once it holds none.
   *
   * @param run the run whose sandbox is wanted
   * @return the sandbox id, null when the run never had one
   */
  private static String sandboxOf(TrainingRun run) {
    return run.getSandboxInstanceRefId() == null
        ? run.getPreviousSandboxInstanceRefId()
        : run.getSandboxInstanceRefId();
  }

  /**
   * The last moment, in epoch ms, at which a console command of the sandbox still belongs to the
   * run: the instant before the start of the next run on the same sandbox, or the instance end when
   * no such run exists or the instance ends first. The run's own end plays no part, so commands
   * typed after the run finished stay with it until the next run starts.
   *
   * @param instance the instance the runs belong to
   * @param run the run whose window is wanted
   * @param runs every run of the instance
   * @return the inclusive end of the run's console command window
   */
  private static long consoleCommandWindowEndMillis(
      TrainingInstance instance, TrainingRun run, Collection<TrainingRun> runs) {
    String sandboxId = sandboxOf(run);
    long instanceEndMillis = toEpochMillis(instance.getEndTime());
    if (sandboxId == null) {
      return instanceEndMillis;
    }
    return runs.stream()
        .filter(other -> sandboxId.equals(sandboxOf(other)))
        .map(TrainingRun::getStartTime)
        .filter(start -> start.isAfter(run.getStartTime()))
        .mapToLong(ExportImportFacade::toEpochMillis)
        .map(nextStartMillis -> nextStartMillis - 1)
        .filter(windowEndMillis -> windowEndMillis < instanceEndMillis)
        .min()
        .orElse(instanceEndMillis);
  }

  private static long toEpochMillis(LocalDateTime utcDateTime) {
    return utcDateTime.toInstant(ZoneOffset.UTC).toEpochMilli();
  }

  /**
   * Writes one entry per assessment holding the answer tallies gathered for its questions.
   *
   * @param zos the archive being assembled
   * @param format the format the entries are written in
   * @param assessmentsDetails the tallies keyed by assessment level id, then by question id
   * @throws IOException when an entry cannot be written
   */
  private void writeAssessmentsDetails(
      ZipOutputStream zos,
      ExportFormat format,
      Map<Long, Map<Long, QuestionAnswersDetailsDTO>> assessmentsDetails)
      throws IOException {
    for (Map.Entry<Long, Map<Long, QuestionAnswersDetailsDTO>> assessmentDetails :
        assessmentsDetails.entrySet()) {
      ZipEntry assessmentDetailsEntry =
          new ZipEntry(
              ASSESSMENTS_ANSWERS_FOLDER
                  + "/assessment-id-"
                  + assessmentDetails.getKey()
                  + "-details"
                  + format.getFileExtension());
      zos.putNextEntry(assessmentDetailsEntry);
      zos.write(format.writeDocument(assessmentDetails.getValue().values()));
    }
  }

  /**
   * Writes the run's audit events into a single entry, one record per event, and picks out the
   * moment each level was started as it goes.
   *
   * @param zos the archive being assembled
   * @param format the format the entries are written in
   * @param run the run whose events are written, used to name the entry
   * @param events the run's events, written in the order given
   * @return the start timestamp of each level that was started, in the order encountered
   * @throws IOException when the entry cannot be written
   */
  private Map<Long, Long> writeEventsAndGetLevelStartTimestampMapping(
      ZipOutputStream zos, ExportFormat format, TrainingRun run, List<AbstractAuditPOJO> events)
      throws IOException {
    ZipEntry eventsEntry =
        new ZipEntry(
            EVENTS_FOLDER
                + "/training_run-id"
                + run.getId()
                + "-events"
                + format.getFileExtension());
    zos.putNextEntry(eventsEntry);
    // Obtain start timestamp of each level, so it can be used later
    Map<Long, Long> levelStartTimestampMapping = new LinkedHashMap<>();

    for (AbstractAuditPOJO event : events) {
      zos.write(format.writeRecord(event));
      if (event.getType().equals(LevelStarted.TYPE)) {
        levelStartTimestampMapping.put(event.getLevel(), event.getTimestamp());
      }
    }
    return levelStartTimestampMapping;
  }

  /**
   * Writes the run's audit events into one entry per level, one record per event, opening a fresh
   * entry wherever the level order changes from one event to the next. Entries are numbered one
   * past the level order they hold.
   *
   * @param zos the archive being assembled
   * @param format the format the entries are written in
   * @param run the run whose events are written, used to name the entries
   * @param events the run's events, split in the order given
   * @throws IOException when an entry cannot be written
   */
  private void writeEventsByLevels(
      ZipOutputStream zos, ExportFormat format, TrainingRun run, List<AbstractAuditPOJO> events)
      throws IOException {
    long currentLevelOrder = events.get(0).getLevelOrder();
    ZipEntry eventsDetailEntry =
        new ZipEntry(
            EVENTS_FOLDER
                + "/training_run-id"
                + run.getId()
                + "-details"
                + "/level"
                + (currentLevelOrder + 1)
                + "-events"
                + format.getFileExtension());
    zos.putNextEntry(eventsDetailEntry);
    for (AbstractAuditPOJO event : events) {
      if (event.getLevelOrder() != currentLevelOrder) {
        currentLevelOrder = event.getLevelOrder();
        eventsDetailEntry =
            new ZipEntry(
                EVENTS_FOLDER
                    + "/training_run-id"
                    + run.getId()
                    + "-details"
                    + "/level"
                    + (currentLevelOrder + 1)
                    + "-events"
                    + format.getFileExtension());
        zos.putNextEntry(eventsDetailEntry);
      }
      zos.write(format.writeRecord(event));
    }
  }

  /**
   * Writes one entry per assessment holding the run's answers to it, one record per answer. An
   * answer to an extended matching question is rewritten into the readable text of the statement
   * and the option it pairs before being written. Every answer is also folded into the tally kept
   * for its question, which carries over between runs of the same assessment.
   *
   * @param zos the archive being assembled
   * @param format the format the entries are written in
   * @param run the run whose answers are written, used to name the entries
   * @param assessmentsDetails the tallies to fold into, keyed by assessment level id, then by
   *     question id, extended in place
   * @throws IOException when an entry cannot be written, or a stored extended matching answer
   *     cannot be read
   */
  private void writeQuestionsAnswers(
      ZipOutputStream zos,
      ExportFormat format,
      TrainingRun run,
      Map<Long, Map<Long, QuestionAnswersDetailsDTO>> assessmentsDetails)
      throws IOException {
    Map<Long, List<QuestionAnswer>> questionsAnswersByAssessments =
        exportImportService.findQuestionsAnswersOfAssessment(run.getId());
    for (Map.Entry<Long, List<QuestionAnswer>> questionsAnswersByAssessment :
        questionsAnswersByAssessments.entrySet()) {
      ZipEntry eventsDetailEntry =
          new ZipEntry(
              ASSESSMENTS_ANSWERS_FOLDER
                  + "/training_run-id-"
                  + run.getId()
                  + "-assessments"
                  + "/assessment-id-"
                  + questionsAnswersByAssessment.getKey()
                  + "-answers"
                  + format.getFileExtension());
      zos.putNextEntry(eventsDetailEntry);

      Map<Long, QuestionAnswersDetailsDTO> questionAnswersDetails =
          assessmentsDetails.getOrDefault(questionsAnswersByAssessment.getKey(), new HashMap<>());
      for (QuestionAnswer questionAnswer : questionsAnswersByAssessment.getValue()) {
        Question question = questionAnswer.getQuestion();
        if (question.getQuestionType() == QuestionType.EMI) {
          Set<QuestionEMIAnswer> emiAnswers =
              objectMapper.readValue(
                  questionAnswer.getAnswers().toString(), new TypeReference<>() {});
          questionAnswer.setAnswers(
              emiAnswers.stream()
                  .map(emiAnswer -> this.mapEmiAnswerToString(question, emiAnswer))
                  .collect(Collectors.toSet()));
        }
        if (!questionAnswersDetails.containsKey(question.getId())) {
          questionAnswersDetails.put(
              question.getId(),
              new QuestionAnswersDetailsDTO(questionAnswer.getQuestion().getText()));
        }
        questionAnswersDetails.get(question.getId()).addAnswers(questionAnswer.getAnswers());
        zos.write(
            format.writeRecord(
                new QuestionAnswerArchiveDTO(question.getText(), questionAnswer.getAnswers())));
      }
      assessmentsDetails.putIfAbsent(questionsAnswersByAssessment.getKey(), questionAnswersDetails);
    }
  }

  /**
   * Renders an extended matching answer as the text of the statement it pairs with the text of the
   * option, both looked up in the question by the orders the answer carries.
   *
   * @param question the question the answer belongs to, supplying the texts
   * @param emiAnswer the answer naming the paired statement and option by order
   * @return the pairing in readable form
   */
  private String mapEmiAnswerToString(Question question, QuestionEMIAnswer emiAnswer) {
    return "{ statement: '"
        + question.getExtendedMatchingStatements().get(emiAnswer.getStatementOrder()).getText()
        + "', option: '"
        + question.getExtendedMatchingOptions().get(emiAnswer.getOptionOrder()).getText()
        + "' }";
  }

  /**
   * Writes the given console commands into a single entry named after the run and the sandbox, one
   * record per command.
   *
   * @param zos the archive being assembled
   * @param format the format the entries are written in
   * @param run the run the commands belong to, used to name the entry
   * @param sandboxId the sandbox the commands belong to, used to name the entry
   * @param consoleCommands the commands to write, in the order given
   * @throws IOException when the entry cannot be written
   */
  private void writeConsoleCommands(
      ZipOutputStream zos,
      ExportFormat format,
      TrainingRun run,
      String sandboxId,
      List<CommandEventDTO> consoleCommands)
      throws IOException {
    ZipEntry consoleCommandsEntry =
        new ZipEntry(
            LOGS_FOLDER
                + "/"
                + sandboxLogName(run, sandboxId)
                + "-useractions"
                + format.getFileExtension());
    zos.putNextEntry(consoleCommandsEntry);
    for (CommandEventDTO command : consoleCommands) {
      zos.write(format.writeRecord(command));
    }
  }

  /** Names a run's console log entries, which stay distinct when runs share one sandbox. */
  private static String sandboxLogName(TrainingRun run, String sandboxId) {
    return "run" + run.getId() + "-sandbox-" + sandboxId;
  }

  /**
   * Writes the sandbox's console commands into one entry per level, each holding the commands
   * issued between that level's start and the next level's start, the last level reaching to the
   * end of the run's console command window. Entries are numbered by the level's position in the
   * mapping rather than by its id.
   *
   * @param zos the archive being assembled
   * @param format the format the entries are written in
   * @param run the run whose sandbox is queried
   * @param sandboxId the sandbox whose commands are written, used to name the entries
   * @param levelStartTimestampMapping the start timestamp of each level, in the order that decides
   *     both the boundaries and the entry numbering
   * @param windowEndMillis the end of the run's console command window in epoch ms, the last
   *     level's upper bound
   * @throws IOException when an entry cannot be written
   */
  private void writeConsoleCommandsDetails(
      ZipOutputStream zos,
      ExportFormat format,
      TrainingRun run,
      String sandboxId,
      Map<Long, Long> levelStartTimestampMapping,
      long windowEndMillis)
      throws IOException {
    List<Long> levelTimestampRanges = new ArrayList<>(levelStartTimestampMapping.values());
    List<Long> levelIds = new ArrayList<>(levelStartTimestampMapping.keySet());
    levelTimestampRanges.add(windowEndMillis);

    for (int i = 0; i < levelIds.size(); i++) {
      List<CommandEventDTO> consoleCommandsByLevel =
          getConsoleCommandsWithinTimeRange(
              sandboxId, levelTimestampRanges.get(i), levelTimestampRanges.get(i + 1));
      ZipEntry consoleCommandsEntryDetails =
          new ZipEntry(
              LOGS_FOLDER
                  + "/"
                  + sandboxLogName(run, sandboxId)
                  + "-details"
                  + "/level"
                  + (i + 1)
                  + "-useractions"
                  + format.getFileExtension());
      zos.putNextEntry(consoleCommandsEntryDetails);
      for (CommandEventDTO command : consoleCommandsByLevel) {
        zos.write(format.writeRecord(command));
      }
    }
  }

  /**
   * Collects the console commands recorded for the given sandbox between the given moments, both
   * ends included.
   *
   * @param sandboxId the sandbox whose commands are wanted
   * @param from earliest moment a command may carry
   * @param to latest moment a command may carry
   * @return the matching console commands, oldest first
   */
  private List<CommandEventDTO> getConsoleCommandsWithinTimeRange(
      String sandboxId, long from, long to) {
    List<TrainingCommand> commands =
        commandEventsService.findAllConsoleCommandsBySandboxAndTimeRange(sandboxId, from, to);
    return eventMapper.mapToListDTO(commands);
  }

  /**
   * Writes the training definition the instance runs, its levels included, as a single entry named
   * after the definition's id.
   *
   * @param zos the archive being assembled
   * @param format the format the entries are written in
   * @param trainingInstance the instance whose definition is written
   * @throws IOException when the entry cannot be written
   * @throws cz.cyberrange.platform.training.api.exceptions.EntityNotFoundException when the
   *     definition the instance names no longer exists
   */
  private void writeTrainingDefinitionInfo(
      ZipOutputStream zos, ExportFormat format, TrainingInstance trainingInstance)
      throws IOException {
    Long trainingDefinitionId = trainingInstance.getTrainingDefinition().getId();
    ExportTrainingDefinitionAndLevelsDTO tD =
        mapToExportWithContent(exportImportService.findById(trainingDefinitionId));
    ZipEntry definitionEntry =
        new ZipEntry("training_definition-id" + trainingDefinitionId + format.getFileExtension());
    zos.putNextEntry(definitionEntry);
    zos.write(format.writeDocument(tD));
  }

  /**
   * Writes the sandbox definition behind the instance's pool as a single entry named after that
   * definition's id. Nothing is written when the instance has no pool assigned.
   *
   * @param zos the archive being assembled
   * @param format the format the entries are written in
   * @param trainingInstance the instance whose pool is resolved
   * @throws IOException when the entry cannot be written
   */
  private void writeSandboxDefinitionInfo(
      ZipOutputStream zos, ExportFormat format, TrainingInstance trainingInstance)
      throws IOException {
    if (trainingInstance.getPoolId() != null) {
      SandboxDefinitionInfo sandboxDefinitionInfo =
          sandboxApiService.getSandboxDefinitionId(trainingInstance.getPoolId());
      ZipEntry sandboxDefinitionEntry =
          new ZipEntry(
              "sandbox_definition-id" + sandboxDefinitionInfo.getId() + format.getFileExtension());
      zos.putNextEntry(sandboxDefinitionEntry);
      zos.write(format.writeDocument(sandboxDefinitionInfo));
    }
  }
}
