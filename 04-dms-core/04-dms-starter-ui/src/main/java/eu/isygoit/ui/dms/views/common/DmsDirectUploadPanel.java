package eu.isygoit.ui.dms.views.common;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vaadin.flow.component.ClientCallable;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import eu.isygoit.dto.common.LinkedFileResponseDto;
import eu.isygoit.dto.common.LinkedFileUploadCompleteRequestDto;
import eu.isygoit.dto.common.LinkedFileUploadPartUrlDto;
import eu.isygoit.dto.common.LinkedFileUploadRequestDto;
import eu.isygoit.dto.common.LinkedFileUploadSessionDto;
import eu.isygoit.i18n.I18n;
import eu.isygoit.remote.dms.LinkedFileService;
import eu.isygoit.ui.common.files.LinkedFilesSupport;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Browser-side direct uploader. File bytes stay in the browser and are sent to SMS.
 */
@Slf4j
public final class DmsDirectUploadPanel extends VerticalLayout {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper().findAndRegisterModules();

    private final LinkedFileService linkedFileService;
    private final Consumer<Boolean> onReadyChanged;
    private final Consumer<String> onCompleted;
    private final Consumer<String> onFailed;
    private final long maximumFileSize;
    private final Span fileNameDisplay = new Span(I18n.t("dms.linkedfile.dialog.upload.no.file.selected"));
    private final Span statusDisplay = new Span(I18n.t("dms.linkedfile.dialog.upload.instruction"));
    private String selectedFileName;
    private String selectedFileContentType;
    private long selectedFileSize;
    private String activeSessionId;

    public DmsDirectUploadPanel(LinkedFileService linkedFileService,
                                long maximumFileSize,
                                Consumer<Boolean> onReadyChanged,
                                Consumer<String> onCompleted,
                                Consumer<String> onFailed) {
        this.linkedFileService = linkedFileService;
        this.maximumFileSize = maximumFileSize;
        this.onReadyChanged = onReadyChanged;
        this.onCompleted = onCompleted;
        this.onFailed = onFailed;
        setPadding(false);
        setSpacing(true);
        setWidthFull();
        addClassName("dms-direct-upload-panel");

        Button selectButton = new Button(I18n.t("dms.linkedfile.dialog.upload.select.file"));
        selectButton.getElement().setAttribute("data-dms-select-file", "");
        fileNameDisplay.addClassNames("wams-upload-file-name", "dms-secondary-text");
        statusDisplay.addClassNames("wams-upload-status", "dms-upload-status");
        statusDisplay.getElement().setAttribute("role", "status");
        statusDisplay.getElement().setAttribute("data-dms-upload-status", "");
        add(selectButton, fileNameDisplay, statusDisplay);

        getElement().executeJs(
                "const root = $0;" +
                        "if (!root._dmsUploadInitialized) {" +
                        "  root._dmsUploadInitialized = true;" +
                        "  const input = document.createElement('input');" +
                        "  input.type = 'file'; input.hidden = true;" +
                        "  input.accept = $1;" +
                        "  root._dmsMessages = {uploading: $2, finalizing: $3, completed: $4, failed: $5};" +
                        "  root.appendChild(input);" +
                        "  const updateStatus = (text) => {" +
                        "    const status = root.querySelector('[data-dms-upload-status]');" +
                        "    if (status) status.textContent = text;" +
                        "  };" +
                        "  const selectFile = (file) => {" +
                        "    if (!file) return;" +
                        "    root._dmsSelectedFile = file;" +
                        "    root.$server.fileSelected(file.name, file.size, file.type || '');" +
                        "  };" +
                        "  root._dmsSetBusy = (busy) => {" +
                        "    const button = root.querySelector('[data-dms-select-file]');" +
                        "    if (button) button.disabled = busy;" +
                        "  };" +
                        "  root.querySelector('[data-dms-select-file]').addEventListener('click', () => input.click());" +
                        "  input.addEventListener('change', () => selectFile(input.files && input.files[0]));" +
                        "  root.addEventListener('dragover', (event) => event.preventDefault());" +
                        "  root.addEventListener('drop', (event) => {" +
                        "    event.preventDefault();" +
                        "    selectFile(event.dataTransfer && event.dataTransfer.files[0]);" +
                        "  });" +
                        "  const put = (blob, url, headers, onProgress) => new Promise((resolve, reject) => {" +
                        "    const xhr = new XMLHttpRequest();" +
                        "    xhr.open('PUT', url, true);" +
                        "    Object.entries(headers || {}).forEach(([name, value]) => xhr.setRequestHeader(name, value));" +
                        "    xhr.upload.onprogress = (event) => { if (event.lengthComputable) onProgress(event.loaded); };" +
                        "    xhr.onload = () => {" +
                        "      if (xhr.status >= 200 && xhr.status < 300) resolve(xhr.getResponseHeader('ETag'));" +
                        "      else reject(new Error('Storage upload failed with HTTP ' + xhr.status));" +
                        "    };" +
                        "    xhr.onerror = () => reject(new Error('Storage upload could not reach the provider'));" +
                        "    xhr.onabort = () => reject(new Error('Storage upload was interrupted'));" +
                        "    xhr.send(blob);" +
                        "  });" +
                        "  root._dmsStartUpload = async (path, category, tagsJson) => {" +
                        "    const file = root._dmsSelectedFile;" +
                        "    let sessionId = null;" +
                        "    try {" +
                        "      if (!file) throw new Error('No file is selected');" +
                        "      root._dmsSetBusy(true);" +
                        "      const session = JSON.parse(await root.$server.initializeDirectUpload(" +
                        "        file.name, file.size, file.type || '', path, category || '', tagsJson));" +
                        "      sessionId = session.sessionId;" +
                        "      if (!sessionId) throw new Error('DMS did not initialize the upload');" +
                        "      if (!session.multipart && session.method !== 'PUT') throw new Error('Unsupported upload method');" +
                        "      const parts = [];" +
                        "      if (session.multipart) {" +
                        "        const partSize = session.partSizeBytes;" +
                        "        if (!partSize || partSize < 1) throw new Error('Invalid multipart part size');" +
                        "        let uploaded = 0;" +
                        "        const count = Math.ceil(file.size / partSize);" +
                        "        for (let partNumber = 1; partNumber <= count; partNumber++) {" +
                        "          const start = (partNumber - 1) * partSize;" +
                        "          const end = Math.min(start + partSize, file.size);" +
                        "          const partUrl = JSON.parse(await root.$server.getDirectUploadPartUrl(sessionId, partNumber));" +
                        "          const etag = await put(file.slice(start, end), partUrl.url, {}, (loaded) => {" +
                        "            updateStatus(root._dmsMessages.uploading + ' ' + Math.floor(((uploaded + loaded) / file.size) * 100) + '%');" +
                        "          });" +
                        "          if (!etag) throw new Error('Storage did not expose the uploaded part ETag');" +
                        "          parts.push({partNumber: partNumber, etag: etag});" +
                        "          uploaded = end;" +
                        "        }" +
                        "      } else {" +
                        "        const etag = await put(file, session.url, session.requiredHeaders || {}, (loaded) => {" +
                        "          updateStatus(root._dmsMessages.uploading + ' ' + Math.floor((loaded / file.size) * 100) + '%');" +
                        "        });" +
                        "      }" +
                        "      updateStatus(root._dmsMessages.finalizing);" +
                        "      const result = JSON.parse(await root.$server.completeDirectUpload(sessionId, JSON.stringify(parts)));" +
                        "      root._dmsSelectedFile = null;" +
                        "      updateStatus(root._dmsMessages.completed);" +
                        "      root.$server.directUploadSucceeded(result.code);" +
                        "    } catch (error) {" +
                        "      if (sessionId) {" +
                        "        try { await root.$server.cancelDirectUpload(sessionId); } catch (ignored) {}" +
                        "      }" +
                        "      root._dmsSetBusy(false);" +
                        "      updateStatus(root._dmsMessages.failed);" +
                        "      root.$server.directUploadFailed(String(error && error.message || 'Upload failed'));" +
                        "    }" +
                        "  };" +
                        "}",
                getElement(), String.join(",", DmsUploadPanel.ACCEPTED_MIME_TYPES),
                I18n.t("dms.linkedfile.dialog.upload.progress"),
                I18n.t("dms.linkedfile.dialog.upload.finalizing"),
                I18n.t("dms.linkedfile.dialog.upload.completed"),
                I18n.t("dms.linkedfile.dialog.upload.failed.status")
        );
    }

    public boolean hasSelectedFile() {
        return selectedFileName != null;
    }

    public void startUpload(String path, String category, Map<String, String> tags) {
        try {
            String tagsJson = OBJECT_MAPPER.writeValueAsString(tags == null ? Map.of() : tags);
            getElement().executeJs("this._dmsStartUpload($0, $1, $2);", path, category, tagsJson);
        } catch (Exception e) {
            throw new IllegalStateException("Unable to prepare direct upload metadata", e);
        }
    }

    @ClientCallable
    public void fileSelected(String fileName, double fileSize, String contentType) {
        if (activeSessionId != null) {
            return;
        }
        if (!StringUtils.hasText(fileName) || !Double.isFinite(fileSize)
                || fileSize != Math.floor(fileSize) || fileSize < 1 || fileSize > maximumFileSize
                || !isAcceptedContentType(contentType)) {
            selectedFileName = null;
            selectedFileContentType = null;
            selectedFileSize = 0;
            fileNameDisplay.setText(I18n.t("dms.linkedfile.dialog.upload.no.file.selected"));
            String reason = !Double.isFinite(fileSize) || fileSize != Math.floor(fileSize)
                    || fileSize > maximumFileSize || fileSize < 1
                    ? I18n.t("dms.linkedfile.dialog.upload.error.file.size")
                    : I18n.t("dms.linkedfile.dialog.upload.error.file.type");
            statusDisplay.setText(I18n.t("dms.linkedfile.dialog.upload.rejected", reason));
            onReadyChanged.accept(false);
            return;
        }
        selectedFileName = fileName;
        selectedFileContentType = contentType;
        selectedFileSize = (long) fileSize;
        fileNameDisplay.setText(I18n.t("dms.linkedfile.dialog.upload.file.name", fileName)
                + " — " + I18n.t("dms.linkedfile.dialog.upload.file.size",
                LinkedFilesSupport.formatFileSize(selectedFileSize)));
        statusDisplay.setText(I18n.t("dms.linkedfile.dialog.upload.file.selected"));
        onReadyChanged.accept(true);
    }

    @ClientCallable
    public String initializeDirectUpload(String fileName, double size, String contentType,
                                         String path, String category, String tagsJson) {
        try {
            if (activeSessionId != null) {
                throw new IllegalStateException("An upload session is already active");
            }
            if (!StringUtils.hasText(selectedFileName) || !selectedFileName.equals(fileName)
                    || size != selectedFileSize || size < 1 || size > maximumFileSize
                    || !Objects.equals(selectedFileContentType, contentType)) {
                throw new IllegalArgumentException("Selected file metadata is invalid");
            }
            Map<String, String> tags = OBJECT_MAPPER.readValue(tagsJson, new TypeReference<>() {
            });
            LinkedFileUploadRequestDto request = new LinkedFileUploadRequestDto(
                    fileName, path, (long) size, contentType, tags, category);
            ResponseEntity<LinkedFileUploadSessionDto> response = linkedFileService.initializeUpload(request);
            if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
                throw new IllegalStateException("DMS returned an empty upload session");
            }
            LinkedFileUploadSessionDto session = response.getBody();
            activeSessionId = session.getSessionId();
            if (!StringUtils.hasText(activeSessionId)) {
                throw new IllegalStateException("DMS returned an invalid upload session");
            }
            if (session.isMultipart()) {
                if (session.getPartSizeBytes() == null || session.getPartSizeBytes() < 1) {
                    throw new IllegalStateException("DMS returned an invalid multipart configuration");
                }
            } else if (!"PUT".equals(session.getMethod()) || !StringUtils.hasText(session.getUrl())) {
                throw new IllegalStateException("DMS returned invalid single-part upload instructions");
            }
            return OBJECT_MAPPER.writeValueAsString(session);
        } catch (Exception e) {
            log.warn("Failed to initialize browser direct upload ({})", e.getClass().getSimpleName());
            throw new IllegalStateException("Unable to initialize the upload session");
        }
    }

    @ClientCallable
    public String getDirectUploadPartUrl(String sessionId, int partNumber) {
        requireActiveSession(sessionId);
        try {
            ResponseEntity<LinkedFileUploadPartUrlDto> response =
                    linkedFileService.getUploadPartUrl(sessionId, partNumber);
            if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null
                    || response.getBody().getPartNumber() != partNumber
                    || !StringUtils.hasText(response.getBody().getUrl())) {
                throw new IllegalStateException("DMS returned an empty part URL");
            }
            return OBJECT_MAPPER.writeValueAsString(response.getBody());
        } catch (Exception e) {
            log.warn("Failed to request a multipart upload URL for part {} ({})",
                    partNumber, e.getClass().getSimpleName());
            throw new IllegalStateException("Unable to prepare a multipart upload part");
        }
    }

    @ClientCallable
    public String completeDirectUpload(String sessionId, String partsJson) {
        requireActiveSession(sessionId);
        try {
            List<LinkedFileUploadCompleteRequestDto.Part> parts =
                    OBJECT_MAPPER.readValue(partsJson, new TypeReference<>() {
                    });
            LinkedFileUploadCompleteRequestDto request = new LinkedFileUploadCompleteRequestDto(parts);
            ResponseEntity<LinkedFileResponseDto> response = linkedFileService.completeUpload(sessionId, request);
            if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null
                    || !StringUtils.hasText(response.getBody().getCode())) {
                throw new IllegalStateException("DMS did not finalize the uploaded file");
            }
            activeSessionId = null;
            return OBJECT_MAPPER.writeValueAsString(Map.of("code", response.getBody().getCode()));
        } catch (Exception e) {
            log.warn("Failed to finalize browser direct upload ({})", e.getClass().getSimpleName());
            throw new IllegalStateException("Unable to finalize the uploaded file");
        }
    }

    @ClientCallable
    public void cancelDirectUpload(String sessionId) {
        if (sessionId == null || !sessionId.equals(activeSessionId)) {
            return;
        }
        try {
            linkedFileService.cancelUpload(sessionId);
        } catch (Exception e) {
            log.warn("Failed to cancel browser direct upload session ({})", e.getClass().getSimpleName());
        } finally {
            activeSessionId = null;
        }
    }

    @ClientCallable
    public void directUploadSucceeded(String code) {
        activeSessionId = null;
        selectedFileName = null;
        selectedFileSize = 0;
        onCompleted.accept(code);
    }

    @ClientCallable
    public void directUploadFailed(String message) {
        activeSessionId = null;
        onFailed.accept(message == null ? "" : message.substring(0, Math.min(message.length(), 300)));
    }

    private void requireActiveSession(String sessionId) {
        if (!StringUtils.hasText(sessionId) || !sessionId.equals(activeSessionId)) {
            throw new IllegalStateException("Upload session does not match the active browser upload");
        }
    }

    private boolean isAcceptedContentType(String contentType) {
        if (!StringUtils.hasText(contentType)) {
            return true;
        }
        return Arrays.stream(DmsUploadPanel.ACCEPTED_MIME_TYPES)
                .anyMatch(acceptedType -> acceptedType.endsWith("/*")
                        ? contentType.startsWith(acceptedType.substring(0, acceptedType.length() - 1))
                        : acceptedType.equalsIgnoreCase(contentType));
    }
}
