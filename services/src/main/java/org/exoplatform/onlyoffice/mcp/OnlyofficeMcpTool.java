/*
 * Copyright (C) 2003-2026 eXo Platform SAS.
 *
 * This is free software; you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as
 * published by the Free Software Foundation; either version 2.1 of
 * the License, or (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public
 * License along with this software; if not, write to the Free
 * Software Foundation, Inc., 51 Franklin St, Fifth Floor, Boston, MA
 * 02110-1301 USA, or see the FSF site: http://www.fsf.org.
 */
package org.exoplatform.onlyoffice.mcp;

import static org.exoplatform.documents.util.MacOsMetadataUtils.isMacOsMetadata;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import javax.jcr.AccessDeniedException;
import javax.jcr.ItemNotFoundException;
import javax.jcr.Node;
import javax.jcr.RepositoryException;
import javax.jcr.Session;

import org.apache.commons.lang3.StringUtils;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.commons.file.services.FileService;
import org.exoplatform.documents.exception.DocumentSharingRefusedException;
import org.exoplatform.documents.model.AbstractNode;
import org.exoplatform.documents.model.DocumentFolderFilter;
import org.exoplatform.documents.model.FileNode;
import org.exoplatform.documents.service.DocumentFileService;
import org.exoplatform.onlyoffice.EditorLinkNotFoundException;
import org.exoplatform.onlyoffice.OfficeDocumentsThumbnailPlugin;
import org.exoplatform.onlyoffice.OnlyofficeEditorService;
import org.exoplatform.onlyoffice.TrashedDocumentAccess;
import org.exoplatform.onlyoffice.mcp.model.OfficeDocumentModel;
import org.exoplatform.onlyoffice.mcp.model.OfficeEditorLinkModel;
import org.exoplatform.onlyoffice.mcp.model.SpreadsheetCellsModel;
import org.exoplatform.portal.config.UserACL;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.cms.documents.security.DocumentKeptInsideRefusedException;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.security.Identity;
import org.exoplatform.social.attachment.AttachmentService;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.upload.UploadService;

import io.meeds.mcp.server.model.ActingIdentity;
import io.meeds.mcp.server.plugin.McpToolPlugin;
import io.meeds.mcp.server.plugin.SpaceScopeResolver;
import io.meeds.mcp.server.tool.util.UploadToolUtils;
import io.meeds.mcp.server.util.McpToolUtils;

/**
 * MCP tools exposing the ONLYOFFICE editor add-on to the AI agent (EVA). The
 * core is a symmetric family of operations-based office tools that both CREATE
 * (no {@code document_id}) and MODIFY (a {@code document_id} is given, saved
 * back as a new version) native office files through the ONLYOFFICE Document
 * Server <b>Document Builder</b>:
 * <ul>
 * <li>{@code edit_spreadsheet} &rarr; xlsx</li>
 * <li>{@code edit_presentation} &rarr; pptx</li>
 * <li>{@code edit_document} &rarr; docx</li>
 * </ul>
 * plus {@code generate_document} (template + search/replace merge),
 * {@code convert_document} (format&rarr;format), {@code export_document_as_pdf}
 * and {@code get_document_editor_link}.
 * <p>
 * Every method acts as the current user: source / target JCR nodes are resolved
 * through a user {@link SessionProvider} (built from the user's ACL identity),
 * so document ACLs are enforced. The Document Builder script and its assets are
 * run through the shared, security-critical
 * {@link OnlyofficeEditorService#runDocBuilderScript} primitive (see its javadoc
 * for the trust model). A {@code null}/empty Document Server result is always
 * translated into an LLM-directed {@link IllegalStateException}.
 * <p>
 * <b>operations argument.</b> The nested operations array is accepted as a JSON
 * <i>string</i> (a JSON array of {@code {"type":...}} objects) because the MCP
 * argument binder does not reliably bind a nested array; it is parsed
 * server-side.
 */
@Service
@Profile("mcp-server")
public class OnlyofficeMcpTool implements McpToolPlugin {

  private static final Log         LOG                = ExoLogger.getExoLogger(OnlyofficeMcpTool.class);

  /** In-app preview URL of a stored file (same shape as the Documents add-on). */
  public static final String       FILE_URL_FORMAT    = "/portal/dw/documents?documentPreviewId=%s";

  /** EMU (English Metric Units) per point, used by the Document Builder shape/chart geometry. */
  private static final int         EMU                = 36000;

  /** Name of the {@link SpaceScopeResolver} that tells the space of a document node. */
  public static final String       DOCUMENT_RESOLVER  = "document";

  /** The largest spreadsheet whose cells are read, the workbook being loaded whole. */
  static final long                MAX_SPREADSHEET_BYTES = SpreadsheetCellReader.MAX_WORKBOOK_BYTES;

  /** A node id as the space scope hands it over: 32 lowercase hexadecimal digits, exactly. */
  private static final Pattern     NODE_ID            = Pattern.compile("[0-9a-f]{32}");

  /** Max bytes fetched for an image referenced by a URL. */
  private static final long        MAX_IMAGE_BYTES    = 15L * 1024 * 1024;

  /** The first sheet of a spreadsheet the Document Builder creates. */
  private static final String      DEFAULT_SHEET_NAME = "Sheet1";

  /** The action a refusal under "Keep documents inside the space" reports for convert_document. */
  private static final String      CONVERT_ACTION     = "convert";

  /** The action a refusal under "Keep documents inside the space" reports for export_document_as_pdf. */
  private static final String      EXPORT_PDF_ACTION  = "exportPdf";

  /** The action a refusal under "Keep documents inside the space" reports for generate_document. */
  private static final String      GENERATE_ACTION    = "generate";

  /** The action a refusal under "Keep documents inside the space" reports for an add_image operation. */
  private static final String      ADD_IMAGE_ACTION   = "addImage";

  private static final String      ADD_IMAGE_TYPE     = "add_image";

  private static final String      CONVERT_FAILED_MSG =
                                                      "The Document Server could not convert this file. "
                                                          + "Verify the ONLYOFFICE Document Server is installed and running, "
                                                          + "and that the source format is supported for this conversion.";

  /** What a caller gets when the repository refuses the access to a document. */
  private static final String      ACCESS_REFUSED_MSG = "You are not allowed to access the document %s.";

  /** What a caller gets when the repository fails on a document, whatever the failure. */
  private static final String      UNREADABLE_MSG     = "The document %s could not be read.";

  /** What a caller gets when the HTML content could not be staged for its conversion. */
  private static final String      HTML_STAGING_FAILED_MSG = "Could not stage the HTML content for conversion.";

  private static final String      HIDDEN_FOLDER_STORE_FAILED_MSG   =
                                                                    "The document cannot be stored next to its source document; "
                                                                        + "pass '%s' to choose a folder you may write to.";

  /** The parameter that names the result's folder in generate_document and convert_document. */
  private static final String      FOLDER_ID_PARAMETER              = "folder_id";

  /** The parameter that names the result's folder in export_document_as_pdf. */
  private static final String      PARENT_FOLDER_ID_PARAMETER       = "parent_folder_id";

  private static final int         IMPORT_POLL_MAX_ATTEMPTS = 20;

  private static final long        IMPORT_POLL_INTERVAL_MS  = 500L;

  private static final int         IMPORT_POLL_PAGE_SIZE    = 200;

  private final OnlyofficeEditorService onlyofficeEditorService;

  private final DocumentFileService     documentFileService;

  private final IdentityManager         identityManager;

  private final UserACL                 userAcl;

  private final RepositoryService       repositoryService;

  private final UploadService           uploadService;

  private final AttachmentService       attachmentService;

  private final FileService             fileService;

  private final TrashService            trashService;

  /** The contributed resolvers that tell the space of an object, looked up at call time. */
  private final ObjectProvider<SpaceScopeResolver> spaceScopeResolvers;

  /**
   * @param onlyofficeEditorService the ONLYOFFICE editor service
   * @param documentFileService reads the documents
   * @param identityManager the social identity manager
   * @param userAcl the user ACL, to build the user's JCR session
   * @param repositoryService the JCR repository service
   * @param uploadService the upload service
   * @param attachmentService the attachment service
   * @param fileService the file service
   * @param trashService tells the documents that are in the trash
   * @param spaceScopeResolvers the resolvers contributed to the MCP server, among which the
   *          {@value #DOCUMENT_RESOLVER} one tells the space of an image node
   */
  public OnlyofficeMcpTool(OnlyofficeEditorService onlyofficeEditorService,
                           DocumentFileService documentFileService,
                           IdentityManager identityManager,
                           UserACL userAcl,
                           RepositoryService repositoryService,
                           UploadService uploadService,
                           AttachmentService attachmentService,
                           FileService fileService,
                           TrashService trashService,
                           ObjectProvider<SpaceScopeResolver> spaceScopeResolvers) {
    this.onlyofficeEditorService = onlyofficeEditorService;
    this.documentFileService = documentFileService;
    this.identityManager = identityManager;
    this.userAcl = userAcl;
    this.repositoryService = repositoryService;
    this.uploadService = uploadService;
    this.attachmentService = attachmentService;
    this.fileService = fileService;
    this.trashService = trashService;
    this.spaceScopeResolvers = spaceScopeResolvers;
  }

  // ---------------------------------------------------------------------------
  // edit_spreadsheet / edit_presentation / edit_document
  // ---------------------------------------------------------------------------

  /**
   * Creates or modifies a spreadsheet (xlsx). Pass {@code document_id} to MODIFY
   * an existing spreadsheet (saved back as a new version), or
   * {@code parent_folder_id}
   * and {@code name} to CREATE a new one. The {@code operations} are applied via
   * the ONLYOFFICE Document Builder.
   * <p>
   * Supported operations (a JSON array string):
   * <ul>
   * <li>{@code {"type":"set_cells","start":"A1","values":[["Region","Sales"],["North",120]]}}</li>
   * <li>{@code {"type":"set_formula","cell":"B4","formula":"=SUM(B2:B3)"}}</li>
   * <li>{@code {"type":"add_chart","chart":"bar|line|pie","range":"Sheet1!$A$1:$B$3","title":"..."}}</li>
   * <li>{@code {"type":"add_sheet","name":"Q3"}} (subsequent ops target the new sheet)</li>
   * </ul>
   *
   * @param documentId optional JCR uuid of an existing spreadsheet to modify
   * @param parentFolderId folder id where a new spreadsheet is created (create mode)
   * @param name new spreadsheet name WITHOUT extension (create mode)
   * @param operations a JSON array string of spreadsheet operations
   * @return the created / modified document (id + name)
   */
  public OfficeDocumentModel editSpreadsheet(String documentId,
                                             String parentFolderId,
                                             String name,
                                             String operations) throws IllegalAccessException, ObjectNotFoundException {
    // Spreadsheets have no add_image operation, so no image-attachment source is plumbed.
    return runEdit("xlsx", documentId, parentFolderId, name, operations, null, null);
  }

  /**
   * Creates or modifies a presentation (pptx). Pass {@code document_id} to MODIFY
   * (saved back as a new version) or {@code parent_folder_id} + {@code name} to
   * CREATE.
   * <p>
   * Supported operations (a JSON array string):
   * <ul>
   * <li>{@code {"type":"add_slide","layout":"title|content|closing","title":"...","bullets":["a","b"]}}</li>
   * <li>{@code {"type":"set_slide","index":0,"title":"...","bullets":[...]}} (replaces the slide content)</li>
   * <li>{@code {"type":"add_image","slide":1,"url":"https://.../pic.png"}} or {@code {"type":"add_image","slide":1,"document_id":"<uuid>"}}</li>
   * </ul>
   * <p>
   * When the user attaches an image in the EVA chat, the agent injects the
   * chat-attachment reference into the top-level {@code attachmentObjectType} /
   * {@code attachmentObjectId} parameters; any {@code add_image} operation that
   * has neither {@code url} nor {@code document_id} then resolves its bytes from
   * that attachment (see {@link #resolveImageBytes}).
   *
   * @param documentId optional JCR uuid of an existing presentation to modify
   * @param parentFolderId folder id where a new presentation is created (create mode)
   * @param name new presentation name WITHOUT extension (create mode)
   * @param operations a JSON array string of presentation operations
   * @param attachmentObjectType object type of the EVA chat-attachment image source (auto-filled by the agent)
   * @param attachmentObjectId object id of the EVA chat-attachment image source (auto-filled by the agent)
   * @return the created / modified document (id + name)
   */
  public OfficeDocumentModel editPresentation(String documentId,
                                              String parentFolderId,
                                              String name,
                                              String operations,
                                              String attachmentObjectType,
                                              String attachmentObjectId) throws IllegalAccessException,
                                                                         ObjectNotFoundException {
    return runEdit("pptx", documentId, parentFolderId, name, operations, attachmentObjectType, attachmentObjectId);
  }

  /**
   * Creates or modifies a text document (docx). Pass {@code document_id} to
   * MODIFY (saved back as a new version) or {@code parent_folder_id} +
   * {@code name} to CREATE.
   * <p>
   * Supported operations (a JSON array string):
   * <ul>
   * <li>{@code {"type":"add_heading","level":1,"text":"..."}}</li>
   * <li>{@code {"type":"add_paragraph","text":"...","bold":false,"italic":false}}</li>
   * <li>{@code {"type":"add_table","rows":[["A","B"],["1","2"]]}}</li>
   * <li>{@code {"type":"add_image","url":"https://.../pic.png"}} or {@code {"type":"add_image","document_id":"<uuid>"}}</li>
   * <li>{@code {"type":"replace_text","search":"{{name}}","replace":"ACME"}}</li>
   * <li>{@code {"type":"set_html","html":"<h1>..</h1>"}} (CREATE only, must be the
   * only operation; authored via the HTML conversion path, not the Builder)</li>
   * </ul>
   * <p>
   * When the user attaches an image in the EVA chat, the agent injects the
   * chat-attachment reference into the top-level {@code attachmentObjectType} /
   * {@code attachmentObjectId} parameters; any {@code add_image} operation that
   * has neither {@code url} nor {@code document_id} then resolves its bytes from
   * that attachment (see {@link #resolveImageBytes}).
   *
   * @param documentId optional JCR uuid of an existing document to modify
   * @param parentFolderId folder id where a new document is created (create mode)
   * @param name new document name WITHOUT extension (create mode)
   * @param operations a JSON array string of document operations
   * @param attachmentObjectType object type of the EVA chat-attachment image source (auto-filled by the agent)
   * @param attachmentObjectId object id of the EVA chat-attachment image source (auto-filled by the agent)
   * @return the created / modified document (id + name)
   */
  public OfficeDocumentModel editDocument(String documentId,
                                          String parentFolderId,
                                          String name,
                                          String operations,
                                          String attachmentObjectType,
                                          String attachmentObjectId) throws IllegalAccessException, ObjectNotFoundException {
    // set_html is authored through the HTML->docx conversion API, not the
    // Builder. It is only supported as the sole operation of a CREATE call.
    JSONArray ops = parseOperations(operations);
    if (containsHtmlOp(ops)) {
      return createDocumentFromHtml(documentId, parentFolderId, name, ops);
    }
    return runEdit("docx", documentId, parentFolderId, name, operations, attachmentObjectType, attachmentObjectId);
  }

  /**
   * Shared CREATE-or-MODIFY orchestration for the three structured office tools:
   * builds the format-specific Document Builder script (CreateFile or OpenFile,
   * apply operations, SaveFile), gathers the referenced assets, runs the shared
   * {@code runDocBuilderScript} primitive, then stores a new file (create) or a
   * new version of the source file (modify).
   */
  private OfficeDocumentModel runEdit(String format,
                                      String documentId,
                                      String parentFolderId,
                                      String name,
                                      String operations,
                                      String attachmentObjectType,
                                      String attachmentObjectId) throws IllegalAccessException, ObjectNotFoundException {
    boolean modify = StringUtils.isNotBlank(documentId);
    if (!modify) {
      if (StringUtils.isBlank(parentFolderId)) {
        throw new IllegalArgumentException("Provide either 'document_id' to modify an existing file, or 'parent_folder_id' (and "
            + "'name') to create a new one. Call get_root_folder_for_user / get_root_folder_by_space / "
            + "get_documents_by_folder_id to obtain a folder id.");
      }
      if (StringUtils.isBlank(name)) {
        throw new IllegalArgumentException("The 'name' parameter is mandatory when creating a new document.");
      }
    }
    JSONArray ops = parseOperations(operations);
    checkScopedImages(ops, attachmentObjectType, attachmentObjectId);

    UserSession userSession = openUserSession();
    try {
      Map<String, byte[]> assets = new LinkedHashMap<>();
      StringBuilder script = new StringBuilder();
      Node target = null;
      if (modify) {
        target = resolveNode(userSession.session(), documentId);
        assets.put("input", readNodeBytes(target, documentId));
        script.append("builder.OpenFile(\"@@ASSET:input@@\", \"\");\n");
      } else {
        script.append("builder.CreateFile(\"").append(format).append("\");\n");
      }
      checkImagesStayInTheirSpace(format, ops, userSession.session(), target, parentFolderId, attachmentObjectId);

      switch (format) {
        case "xlsx":
          appendSpreadsheetOps(ops, script, modify ? assets.get("input") : null);
          break;
        case "pptx":
          appendPresentationOps(ops, script, assets, userSession.session(), !modify, attachmentObjectType, attachmentObjectId);
          break;
        default:
          appendDocumentOps(ops, script, assets, userSession.session(), attachmentObjectType, attachmentObjectId);
          break;
      }

      String outputName = "result." + format;
      script.append("builder.SaveFile(\"").append(format).append("\", \"").append(outputName).append("\");\n");
      script.append("builder.CloseFile();\n");

      byte[] out = onlyofficeEditorService.runDocBuilderScript(script.toString(),
                                                               assets,
                                                               format,
                                                               outputName,
                                                               getCurrentUserName());
      if (out == null || out.length == 0) {
        throw new IllegalStateException(CONVERT_FAILED_MSG);
      }
      if (modify) {
        try {
          onlyofficeEditorService.saveNewVersion(target, out, getCurrentUserName());
        } catch (RepositoryException e) {
          throw unreadable(e, documentId);
        }
        return toModelFromNode(target, documentId);
      }
      return importContent(parentFolderId, appendExtension(name, format), out);
    } finally {
      userSession.close();
    }
  }

  // ---------------------------------------------------------------------------
  // Space scope: the images an edit may add while the run is limited to a space
  // ---------------------------------------------------------------------------

  /**
   * @return true when the current call is limited to a space; also true when
   *         its identity can't be read, which a limited call must never be
   *         taken for the opposite of
   */
  protected boolean isSpaceScoped() {
    try {
      ActingIdentity identity = McpToolUtils.getCurrentActingIdentity();
      return identity != null && identity.spaceScope() != null;
    } catch (IllegalStateException e) {
      return true;
    }
  }

  /**
   * @return the id of the space the current call is limited to, or null when
   *         it isn't limited or its identity can't be read
   */
  protected Long getSpaceScope() {
    try {
      ActingIdentity identity = McpToolUtils.getCurrentActingIdentity();
      return identity == null ? null : identity.spaceScope();
    } catch (IllegalStateException e) {
      return null;
    }
  }

  /**
   * While the call is limited to a space, accepts an {@code add_image}
   * operation only when it names an image node already in that space: an image
   * by {@code url}, by an {@code attachment_object_*} (on the operation or on
   * the tool) or by a node of another space is refused, and so is an operation
   * that names no node. Without a space scope, nothing is checked.
   *
   * @param ops the operations of the call
   * @param attachmentObjectType the tool-level attachment object type, if any
   * @param attachmentObjectId the tool-level attachment object id, if any
   */
  private void checkScopedImages(JSONArray ops, String attachmentObjectType, String attachmentObjectId) {
    if (!isSpaceScoped()) {
      return;
    }
    Long spaceScope = getSpaceScope();
    for (int i = 0; i < ops.length(); i++) {
      JSONObject op = ops.getJSONObject(i);
      if (!"add_image".equals(op.optString("type", ""))) {
        continue;
      }
      if (spaceScope == null) {
        throw scopedImageRefused(null, "its space can't be read, so no image can be added");
      }
      if (StringUtils.isNotBlank(op.optString("url", ""))) {
        throw scopedImageRefused(spaceScope, "an image can't be added from a url");
      }
      if (StringUtils.isNotBlank(op.optString("attachment_object_type", ""))
          || StringUtils.isNotBlank(op.optString("attachment_object_id", ""))
          || StringUtils.isNotBlank(attachmentObjectType)
          || StringUtils.isNotBlank(attachmentObjectId)) {
        throw scopedImageRefused(spaceScope, "an attached image can't be added");
      }
      String documentId = op.optString("document_id", "");
      String imageDocumentId = op.optString("image_document_id", "");
      if (StringUtils.isBlank(documentId) && StringUtils.isBlank(imageDocumentId)) {
        throw scopedImageRefused(spaceScope, "an image can only be added by the 'document_id' of an image file of that space");
      }
      checkImageNodeInSpace(documentId, spaceScope);
      checkImageNodeInSpace(imageDocumentId, spaceScope);
    }
  }

  /**
   * Refuses an image node that is not exactly a lowercase 32 hexadecimal
   * digits id, or that the {@value #DOCUMENT_RESOLVER} resolver does not place
   * in the space; a blank id is skipped.
   *
   * @param nodeId the image node id, may be blank
   * @param spaceScope the space the call is limited to
   */
  private void checkImageNodeInSpace(String nodeId, Long spaceScope) {
    if (StringUtils.isBlank(nodeId)) {
      return;
    }
    if (!NODE_ID.matcher(nodeId).matches()) {
      throw scopedImageRefused(spaceScope, "image %s isn't a file id".formatted(nodeId));
    }
    List<SpaceScopeResolver> resolvers = spaceScopeResolvers == null ?
                                                                     List.of() :
                                                                     spaceScopeResolvers.orderedStream()
                                                                                        .filter(r -> DOCUMENT_RESOLVER.equals(nameOf(r)))
                                                                                        .toList();
    if (resolvers.size() != 1) {
      throw scopedImageRefused(spaceScope, "the space of an image can't be told");
    }
    Long imageSpace;
    try {
      imageSpace = resolvers.get(0).spaceOf(nodeId);
    } catch (RuntimeException e) {
      LOG.warn("The space of image {} couldn't be read: the image is refused", nodeId, e);
      imageSpace = null;
    }
    if (!spaceScope.equals(imageSpace)) {
      throw scopedImageRefused(spaceScope, "image %s isn't a file of that space".formatted(nodeId));
    }
  }

  /**
   * @param resolver a contributed resolver
   * @return its name, null when it fails to give one
   */
  private static String nameOf(SpaceScopeResolver resolver) {
    try {
      return resolver.getName();
    } catch (RuntimeException e) {
      return null;
    }
  }

  /**
   * @param spaceScope the space the call is limited to, null when unknown
   * @param reason why the image is refused
   * @return the refusal, worded for the model
   */
  private static IllegalArgumentException scopedImageRefused(Long spaceScope, String reason) {
    return new IllegalArgumentException("Not executed: while this run is limited to the space with id %s, %s. Add only an image file already stored in that space, by its 'document_id', or leave the image out."
        .formatted(spaceScope == null ? "(unknown)" : spaceScope, reason));
  }

  // ---------------------------------------------------------------------------
  // generate_document (template + search/replace merge)
  // ---------------------------------------------------------------------------

  /**
   * Generates a new document from a template by replacing every placeholder with
   * its value (a search/replace merge run through the Document Builder). Unlike
   * {@code edit_document}'s {@code replace_text} (which edits a document in place
   * for one-off substitutions), this is the template-fill workflow: it always
   * CREATES a new file from a template document and takes the whole placeholder
   * map at once.
   *
   * @param templateDocumentId the JCR uuid of the template document (e.g. a docx
   *          with {@code {{client}}} placeholders)
   * @param folderId optional destination folder; defaults to the template's folder
   * @param name the produced document name WITHOUT extension; defaults to the
   *          template name
   * @param data a JSON object string mapping each placeholder to its replacement,
   *          e.g. {@code {"{{client}}":"ACME","{{amount}}":"42,000 EUR"}}
   * @return the generated document (id + name)
   */
  public OfficeDocumentModel generateDocument(String templateDocumentId,
                                              String folderId,
                                              String name,
                                              String data) throws IllegalAccessException, ObjectNotFoundException {
    if (StringUtils.isBlank(templateDocumentId)) {
      throw new IllegalArgumentException("The 'template_document_id' parameter is mandatory (the JCR uuid of the template).");
    }
    JSONObject dataObject = parseObject(data, "data");
    if (dataObject.length() == 0) {
      throw new IllegalArgumentException("The 'data' parameter must be a non-empty JSON object mapping each placeholder to "
          + "its replacement value, e.g. {\"{{client}}\":\"ACME\"}.");
    }
    UserSession userSession = openUserSession();
    try {
      Node template = resolveNode(userSession.session(), templateDocumentId);
      if (StringUtils.isNotBlank(folderId)) {
        checkCanCopyInto(templateDocumentId, folderId, GENERATE_ACTION);
      }
      Map<String, byte[]> assets = new LinkedHashMap<>();
      assets.put("input", readNodeBytes(template, templateDocumentId));

      StringBuilder script = new StringBuilder();
      script.append("builder.OpenFile(\"@@ASSET:input@@\", \"\");\n");
      script.append("var oDocument = Api.GetDocument();\n");
      for (String search : dataObject.keySet()) {
        String replace = String.valueOf(dataObject.get(search));
        script.append("oDocument.SearchAndReplace({\"searchString\":")
              .append(jsString(search))
              .append(", \"replaceString\":")
              .append(jsString(replace))
              .append("});\n");
      }
      script.append("builder.SaveFile(\"docx\", \"result.docx\");\n");
      script.append("builder.CloseFile();\n");

      byte[] out = onlyofficeEditorService.runDocBuilderScript(script.toString(),
                                                               assets,
                                                               "docx",
                                                               "result.docx",
                                                               getCurrentUserName());
      if (out == null || out.length == 0) {
        throw new IllegalStateException(CONVERT_FAILED_MSG);
      }
      String baseName = StringUtils.isNotBlank(name) ? name : stripExtension(nodeTitleOrName(template));
      return importNextToSource(template,
                                templateDocumentId,
                                folderId,
                                FOLDER_ID_PARAMETER,
                                appendExtension(baseName, "docx"),
                                out);
    } finally {
      userSession.close();
    }
  }

  // ---------------------------------------------------------------------------
  // convert_document (format -> format)
  // ---------------------------------------------------------------------------

  /**
   * Converts an existing office document to another format using the ONLYOFFICE
   * Document Server, storing the result as {@code <originalName>.<target_format>}.
   *
   * @param documentId the JCR uuid of the source document
   * @param targetFormat the produced format, e.g. docx, xlsx, pptx, odt, pdf, csv
   * @param folderId optional destination folder; defaults to the source folder
   * @return the created document (id + name)
   */
  public OfficeDocumentModel convertDocument(String documentId,
                                             String targetFormat,
                                             String folderId) throws IllegalAccessException, ObjectNotFoundException {
    if (StringUtils.isBlank(documentId)) {
      throw new IllegalArgumentException("The 'document_id' parameter is mandatory (the JCR uuid of the document to convert).");
    }
    if (StringUtils.isBlank(targetFormat)) {
      throw new IllegalArgumentException("The 'target_format' parameter is mandatory, e.g. docx, xlsx, pptx, odt, pdf, csv.");
    }
    String target = normalizeExtension(targetFormat);
    UserSession userSession = openUserSession();
    try {
      Node node = resolveNode(userSession.session(), documentId);
      if (StringUtils.isNotBlank(folderId)) {
        checkCanCopyInto(documentId, folderId, CONVERT_ACTION);
      }
      String baseName = stripExtension(nodeTitleOrName(node));
      String originalType = extensionOf(nodeTitleOrName(node));
      byte[] converted = onlyofficeEditorService.convertNodeContent(node, target, originalType, getCurrentUserName());
      if (converted == null || converted.length == 0) {
        throw new IllegalStateException(CONVERT_FAILED_MSG);
      }
      return importNextToSource(node, documentId, folderId, FOLDER_ID_PARAMETER, baseName + "." + target, converted);
    } finally {
      userSession.close();
    }
  }

  // ---------------------------------------------------------------------------
  // export_document_as_pdf
  // ---------------------------------------------------------------------------

  /**
   * Exports an existing office document as a PDF, stored as {@code <name>.pdf}.
   *
   * @param documentId the JCR uuid of the source document
   * @param parentFolderId optional destination folder; defaults to the source folder
   * @return the created PDF document (id + name)
   */
  public OfficeDocumentModel exportDocumentAsPdf(String documentId,
                                                 String parentFolderId) throws IllegalAccessException,
                                                                        ObjectNotFoundException {
    if (StringUtils.isBlank(documentId)) {
      throw new IllegalArgumentException("The 'document_id' parameter is mandatory (the JCR uuid of the document to export).");
    }
    UserSession userSession = openUserSession();
    try {
      Node node = resolveNode(userSession.session(), documentId);
      if (StringUtils.isNotBlank(parentFolderId)) {
        checkCanCopyInto(documentId, parentFolderId, EXPORT_PDF_ACTION);
      }
      String baseName = stripExtension(nodeTitleOrName(node));
      byte[] pdf;
      try {
        pdf = onlyofficeEditorService.convertNodeContentToPdf(node, getCurrentUserName());
      } catch (RepositoryException e) {
        throw unreadable(e, documentId);
      }
      if (pdf == null || pdf.length == 0) {
        throw new IllegalStateException(CONVERT_FAILED_MSG);
      }
      return importNextToSource(node, documentId, parentFolderId, PARENT_FOLDER_ID_PARAMETER, baseName + ".pdf", pdf);
    } finally {
      userSession.close();
    }
  }

  // ---------------------------------------------------------------------------
  // get_document_editor_link
  // ---------------------------------------------------------------------------

  /**
   * Returns the ONLYOFFICE online editor URL of a document, so it can be opened
   * for editing. The user must have edit permission on the document.
   *
   * @param documentId the JCR uuid of the document
   * @return the document id, name and editor URL
   */
  public OfficeEditorLinkModel getDocumentEditorLink(String documentId) throws IllegalAccessException,
                                                                        ObjectNotFoundException {
    if (StringUtils.isBlank(documentId)) {
      throw new IllegalArgumentException("The 'document_id' parameter is mandatory (the JCR uuid of the document).");
    }
    UserSession userSession = openUserSession();
    try {
      Node node = resolveNode(userSession.session(), documentId);
      String baseUrl = System.getProperty("exo.base.url");
      if (StringUtils.isBlank(baseUrl)) {
        throw new IllegalStateException("The platform base URL (exo.base.url) is not configured, so no editor link can be built.");
      }
      URI uri = URI.create(baseUrl);
      String link;
      try {
        link = onlyofficeEditorService.getEditorLink(node, uri.getScheme(), uri.getHost(), uri.getPort());
      } catch (EditorLinkNotFoundException e) {
        throw new IllegalAccessException(("The document %s cannot be opened in the online editor: it is not an editable office "
            + "document, or you do not have edit permission on it.").formatted(documentId));
      } catch (RepositoryException e) {
        throw unreadable(e, documentId);
      }
      return new OfficeEditorLinkModel(documentId, nodeTitleOrName(node), link);
    } finally {
      userSession.close();
    }
  }

  // ---------------------------------------------------------------------------
  // get_spreadsheet_cells
  // ---------------------------------------------------------------------------

  /**
   * Reads the cells of a range of one sheet of a spreadsheet the user can
   * read, each with its A1 position, its value and its formula, plus the list
   * of the workbook's sheets, so a grid can be filled back in its own format
   * with {@code edit_spreadsheet}. Read from the file as stored: a formula's
   * value is the one computed when the file was last saved.
   *
   * @param documentId the JCR uuid of the spreadsheet
   * @param sheet the sheet to read, blank for the active one
   * @param range the range in A1 notation, blank for the sheet's used range
   * @return the sheets and the non-empty cells of the range
   * @throws IllegalAccessException when the user can't read the document
   * @throws ObjectNotFoundException when the document doesn't exist
   */
  public SpreadsheetCellsModel getSpreadsheetCells(String documentId,
                                                   String sheet,
                                                   String range) throws IllegalAccessException, ObjectNotFoundException {
    if (StringUtils.isBlank(documentId)) {
      throw new IllegalArgumentException("The 'document_id' parameter is mandatory (the JCR uuid of the spreadsheet).");
    }
    UserSession userSession = openUserSession();
    try {
      Node node = resolveNode(userSession.session(), documentId);
      checkSpreadsheetSize(node, documentId);
      return SpreadsheetCellReader.read(documentId, nodeTitleOrName(node), readNodeBytes(node, documentId), sheet, range);
    } finally {
      userSession.close();
    }
  }

  /**
   * Refuses a spreadsheet too large to be read in memory, before reading it.
   *
   * @param node the spreadsheet node
   * @param documentId its id
   */
  private void checkSpreadsheetSize(Node node, String documentId) {
    long size;
    try {
      size = node.getNode("jcr:content").getProperty("jcr:data").getLength();
    } catch (RepositoryException e) {
      size = -1;
    }
    if (size > MAX_SPREADSHEET_BYTES) {
      throw new IllegalArgumentException(("The spreadsheet %s is %d MB, over the %d MB its cells can be read from. "
          + "Read its text with get_document_content_by_id instead.").formatted(documentId,
                                                                            size / (1024 * 1024),
                                                                            MAX_SPREADSHEET_BYTES / (1024 * 1024)));
    }
  }

  // ---------------------------------------------------------------------------
  // Document Builder script generators (lean, per format)
  // ---------------------------------------------------------------------------

  /**
   * Appends the spreadsheet operations to the script. An operation names the
   * sheet it writes in with {@code sheet}; without it, it writes in the active
   * sheet, or the last one added. Naming a sheet never activates it, so the
   * sheet the workbook opens on, and a PDF export shows, stays the same.
   *
   * @param ops the operations
   * @param s the script
   * @param input the spreadsheet modified, null when one is created
   */
  private void appendSpreadsheetOps(JSONArray ops, StringBuilder s, byte[] input) {
    s.append("var oWorksheet = Api.GetActiveSheet();\n");
    boolean sheetAdded = false;
    List<String> sheetNames = null;
    List<String> addedSheets = new ArrayList<>();
    for (int i = 0; i < ops.length(); i++) {
      JSONObject op = ops.getJSONObject(i);
      String type = opType(op);
      String ws = "oWorksheet";
      if (StringUtils.isNotBlank(op.optString("sheet", null)) && !"add_sheet".equals(type)) {
        if (sheetNames == null) {
          sheetNames = input == null ? List.of(DEFAULT_SHEET_NAME) : SpreadsheetCellReader.sheetNames(input);
        }
        List<String> knownSheets = new ArrayList<>(sheetNames);
        knownSheets.addAll(addedSheets);
        String sheetName = SpreadsheetCellReader.findSheetName(knownSheets, op.getString("sheet"));
        if (sheetName == null) {
          throw new IllegalArgumentException(("The spreadsheet has no sheet named '%s'. Its sheets are: %s. Add it first with "
              + "an add_sheet operation, or name one of them.").formatted(op.getString("sheet"), String.join(", ", knownSheets)));
        }
        ws = "__sheet" + i;
        s.append("var ").append(ws).append(" = Api.GetSheet(").append(jsString(sheetName)).append(");\n");
      }
      switch (type) {
        case "set_cells": {
          String start = op.optString("start", "A1");
          int[] rc = cellToRowCol(start);
          JSONArray rows = op.optJSONArray("values");
          if (rows == null) {
            throw new IllegalArgumentException("set_cells requires a 'values' 2D array, e.g. [[\"A\",\"B\"],[1,2]].");
          }
          for (int r = 0; r < rows.length(); r++) {
            JSONArray cols = rows.optJSONArray(r);
            if (cols == null) {
              continue;
            }
            for (int c = 0; c < cols.length(); c++) {
              Object value = cols.get(c);
              s.append(ws).append(".GetRangeByNumber(")
               .append(rc[0] + r)
               .append(", ")
               .append(rc[1] + c)
               .append(").SetValue(")
               .append(jsValue(value))
               .append(");\n");
            }
          }
          break;
        }
        case "set_formula": {
          String cell = requireString(op, "cell", "set_formula");
          String formula = requireString(op, "formula", "set_formula");
          s.append(ws).append(".GetRange(").append(jsString(cell)).append(").SetValue(").append(jsString(formula)).append(");\n");
          break;
        }
        case "add_chart": {
          String chartType = normalizeChartType(op.optString("chart", op.optString("type_chart", "bar")));
          String range = requireString(op, "range", "add_chart");
          String title = op.optString("title", "");
          s.append("var oChart = ").append(ws).append(".AddChart(")
           .append(jsString(range))
           .append(", true, ")
           .append(jsString(chartType))
           .append(", 2, ")
           .append(100 * EMU)
           .append(", ")
           .append(70 * EMU)
           .append(", 3, 0, 8, 0);\n");
          if (StringUtils.isNotBlank(title)) {
            s.append("oChart.SetTitle(").append(jsString(title)).append(", 14);\n");
          }
          break;
        }
        case "add_sheet": {
          String sheetName = requireString(op, "name", "add_sheet");
          s.append("Api.AddSheet(").append(jsString(sheetName)).append(");\n");
          s.append("oWorksheet = Api.GetActiveSheet();\n");
          sheetAdded = true;
          addedSheets.add(sheetName);
          break;
        }
        default:
          throw unsupportedOp(type, "edit_spreadsheet");
      }
    }
    // ONLYOFFICE xlsx->PDF conversion (convert_document / export_document_as_pdf via the
    // Document Server /converter) exports ONLY the ACTIVE sheet. Api.AddSheet leaves the
    // newly-added (usually empty) sheet active, so exporting such a spreadsheet produced a
    // blank ~2KB PDF. Re-activating the first (data) sheet before SaveFile makes the primary
    // sheet the one exported. Verified against the live Document Server: with the empty added
    // sheet left active the PDF was 1936 bytes (blank); re-activating Sheet1 yielded a 26KB PDF
    // with the full table + chart. (SetPrintArea is NOT available on the builder Api here — it
    // fails with docbuilder error -3 — so activating the data sheet is the working fix.)
    if (sheetAdded) {
      s.append("Api.GetSheets()[0].SetActive();\n");
      s.append("oWorksheet = Api.GetActiveSheet();\n");
    }
  }

  private void appendPresentationOps(JSONArray ops,
                                     StringBuilder s,
                                     Map<String, byte[]> assets,
                                     Session session,
                                     boolean create,
                                     String attachmentObjectType,
                                     String attachmentObjectId)
                                                                                                                  throws IllegalAccessException,
                                                                                                                  ObjectNotFoundException {
    s.append("var oPresentation = Api.GetPresentation();\n");
    s.append("var __fill = Api.CreateSolidFill(Api.CreateRGBColor(255, 255, 255));\n");
    s.append("var __stroke = Api.CreateStroke(0, Api.CreateNoFill());\n");
    // Explicit BLACK text fill. Api.CreateShape gives the shape a default style whose
    // fontRef is the "lt1" (light-1 = white) theme colour, meant for a colour-filled
    // shape. Because we override the shape fill to white, a run WITHOUT an explicit
    // colour renders as white-on-white and is invisible (the slides looked empty even
    // though the text was present in the XML). Every run below sets this fill so the
    // title + bullets are actually visible. Verified against the live Document Server:
    // without SetFill the pptx->PDF page was blank; with it the text renders in black.
    s.append("var __textFill = Api.CreateSolidFill(Api.CreateRGBColor(0, 0, 0));\n");
    // Helper: (re)build a slide's text with a title + bullet lines.
    s.append("function __setSlideText(oSlide, title, bullets) {\n")
     .append("  oSlide.RemoveAllObjects();\n")
     .append("  if (title) {\n")
     .append("    var t = Api.CreateShape(\"rect\", 300*").append(EMU).append(", 50*").append(EMU).append(", __fill, __stroke);\n")
     .append("    t.SetPosition(20*").append(EMU).append(", 20*").append(EMU).append(");\n")
     .append("    var tp = t.GetContent().GetElement(0);\n")
     .append("    var tr = Api.CreateRun(); tr.AddText(title); tr.SetBold(true); tr.SetFontSize(32); tr.SetFill(__textFill); tp.AddElement(tr);\n")
     .append("    oSlide.AddObject(t);\n")
     .append("  }\n")
     .append("  if (bullets && bullets.length) {\n")
     .append("    var b = Api.CreateShape(\"rect\", 500*").append(EMU).append(", 300*").append(EMU).append(", __fill, __stroke);\n")
     .append("    b.SetPosition(20*").append(EMU).append(", 90*").append(EMU).append(");\n")
     .append("    var doc = b.GetContent();\n")
     .append("    for (var i = 0; i < bullets.length; i++) {\n")
     .append("      var p = (i === 0) ? doc.GetElement(0) : Api.CreateParagraph();\n")
     .append("      if (i !== 0) doc.Push(p);\n")
     .append("      var r = Api.CreateRun(); r.AddText(\"\\u2022 \" + bullets[i]); r.SetFontSize(18); r.SetFill(__textFill); p.AddElement(r);\n")
     .append("    }\n")
     .append("    oSlide.AddObject(b);\n")
     .append("  }\n")
     .append("}\n");

    int imageIndex = 0;
    // On CREATE, builder.CreateFile("pptx") starts the presentation with one blank
    // default slide (index 0). The first add_slide must POPULATE that default slide
    // instead of appending a new one, otherwise every created presentation opens on a
    // leading blank slide. Consumed by the first add_slide (or cancelled by a set_slide,
    // which already targets an existing slide, so a later add_slide appends normally).
    boolean reuseDefaultSlide = create;
    for (int i = 0; i < ops.length(); i++) {
      JSONObject op = ops.getJSONObject(i);
      String type = opType(op);
      switch (type) {
        case "add_slide": {
          if (reuseDefaultSlide) {
            s.append("var oSlide = oPresentation.GetSlideByIndex(0);\n");
            reuseDefaultSlide = false;
          } else {
            s.append("var oSlide = Api.CreateSlide(); oPresentation.AddSlide(oSlide);\n");
          }
          s.append("__setSlideText(oSlide, ")
           .append(jsString(op.optString("title", "")))
           .append(", ")
           .append(jsStringArray(op.optJSONArray("bullets")))
           .append(");\n");
          break;
        }
        case "set_slide": {
          reuseDefaultSlide = false;
          int index = op.optInt("index", 0);
          s.append("var oSlide = oPresentation.GetSlideByIndex(").append(index).append(");\n");
          s.append("if (oSlide) __setSlideText(oSlide, ")
           .append(jsString(op.optString("title", "")))
           .append(", ")
           .append(jsStringArray(op.optJSONArray("bullets")))
           .append(");\n");
          break;
        }
        case "add_image": {
          int index = op.optInt("slide", op.optInt("index", 0));
          String assetName = "img" + (imageIndex++);
          assets.put(assetName + ".png", resolveImageBytes(op, session, attachmentObjectType, attachmentObjectId));
          s.append("var oImgSlide = oPresentation.GetSlideByIndex(").append(index).append(");\n");
          s.append("if (oImgSlide) { var oImage = Api.CreateImage(\"@@ASSET:")
           .append(assetName)
           .append(".png@@\", 120*").append(EMU).append(", 90*").append(EMU).append("); oImage.SetPosition(30*")
           .append(EMU).append(", 100*").append(EMU).append("); oImgSlide.AddObject(oImage); }\n");
          break;
        }
        default:
          throw unsupportedOp(type, "edit_presentation");
      }
    }
  }

  private void appendDocumentOps(JSONArray ops,
                                 StringBuilder s,
                                 Map<String, byte[]> assets,
                                 Session session,
                                 String attachmentObjectType,
                                 String attachmentObjectId) throws IllegalAccessException, ObjectNotFoundException {
    s.append("var oDocument = Api.GetDocument();\n");
    int imageIndex = 0;
    for (int i = 0; i < ops.length(); i++) {
      JSONObject op = ops.getJSONObject(i);
      String type = opType(op);
      switch (type) {
        case "add_heading": {
          int level = clamp(op.optInt("level", 1), 1, 6);
          String text = requireString(op, "text", "add_heading");
          int size = 32 - (level - 1) * 4;
          s.append("var oP = Api.CreateParagraph(); var oR = Api.CreateRun(); oR.AddText(")
           .append(jsString(text))
           .append("); oR.SetBold(true); oR.SetFontSize(")
           .append(Math.max(size, 16))
           .append("); oP.AddElement(oR); oDocument.Push(oP);\n");
          break;
        }
        case "add_paragraph": {
          String text = requireString(op, "text", "add_paragraph");
          boolean bold = op.optBoolean("bold", false);
          boolean italic = op.optBoolean("italic", false);
          s.append("var oP = Api.CreateParagraph(); var oR = Api.CreateRun(); oR.AddText(").append(jsString(text)).append(");");
          if (bold) {
            s.append(" oR.SetBold(true);");
          }
          if (italic) {
            s.append(" oR.SetItalic(true);");
          }
          s.append(" oP.AddElement(oR); oDocument.Push(oP);\n");
          break;
        }
        case "add_table": {
          JSONArray rows = op.optJSONArray("rows");
          if (rows == null || rows.length() == 0) {
            throw new IllegalArgumentException("add_table requires a non-empty 'rows' 2D array.");
          }
          int rowCount = rows.length();
          int colCount = 0;
          for (int r = 0; r < rowCount; r++) {
            JSONArray cols = rows.optJSONArray(r);
            if (cols != null) {
              colCount = Math.max(colCount, cols.length());
            }
          }
          if (colCount == 0) {
            throw new IllegalArgumentException("add_table rows must contain at least one column.");
          }
          // ONLYOFFICE Document Builder's Api.CreateTable is (nRows, nCols) — rows first.
          // Emitting (colCount, rowCount) built a table with too few rows, so GetRow(r) for
          // the later rows threw "Row index out of bounds" (docbuilder ExitCode error:-80).
          // Verified against the live Document Server: CreateTable(rowCount, colCount) is correct.
          s.append("var oTable = Api.CreateTable(").append(rowCount).append(", ").append(colCount).append(");\n");
          s.append("oTable.SetWidth(\"percent\", 100);\n");
          for (int r = 0; r < rowCount; r++) {
            JSONArray cols = rows.optJSONArray(r);
            if (cols == null) {
              continue;
            }
            for (int c = 0; c < cols.length() && c < colCount; c++) {
              s.append("oTable.GetRow(").append(r).append(").GetCell(").append(c)
               .append(").GetContent().GetElement(0).AddText(").append(jsString(String.valueOf(cols.get(c)))).append(");\n");
            }
          }
          s.append("oDocument.Push(oTable);\n");
          break;
        }
        case "add_image": {
          String assetName = "img" + (imageIndex++);
          assets.put(assetName + ".png", resolveImageBytes(op, session, attachmentObjectType, attachmentObjectId));
          s.append("var oImg = Api.CreateImage(\"@@ASSET:")
           .append(assetName)
           .append(".png@@\", 120*").append(EMU).append(", 90*").append(EMU).append(");\n");
          s.append("var oImgP = Api.CreateParagraph(); oImgP.AddDrawing(oImg); oDocument.Push(oImgP);\n");
          break;
        }
        case "replace_text": {
          String search = requireString(op, "search", "replace_text");
          String replace = op.optString("replace", "");
          s.append("oDocument.SearchAndReplace({\"searchString\":")
           .append(jsString(search))
           .append(", \"replaceString\":")
           .append(jsString(replace))
           .append("});\n");
          break;
        }
        default:
          throw unsupportedOp(type, "edit_document");
      }
    }
  }

  // ---------------------------------------------------------------------------
  // HTML -> docx (set_html), preserved from the former create_office_document
  // ---------------------------------------------------------------------------

  private OfficeDocumentModel createDocumentFromHtml(String documentId,
                                                     String parentFolderId,
                                                     String name,
                                                     JSONArray ops) throws IllegalAccessException, ObjectNotFoundException {
    if (StringUtils.isNotBlank(documentId)) {
      throw new IllegalArgumentException("The 'set_html' operation authors a brand-new document from HTML and cannot modify an "
          + "existing one. Omit 'document_id', or use structured operations (add_heading / add_paragraph / ...) to edit a document.");
    }
    if (ops.length() != 1) {
      throw new IllegalArgumentException("The 'set_html' operation cannot be combined with other operations in one call. "
          + "Send it alone to author a document from HTML, or use only structured operations.");
    }
    if (StringUtils.isBlank(parentFolderId)) {
      throw new IllegalArgumentException("The 'parent_folder_id' parameter is mandatory to create a document from HTML.");
    }
    if (StringUtils.isBlank(name)) {
      throw new IllegalArgumentException("The 'name' parameter is mandatory to create a document from HTML.");
    }
    String html = ops.getJSONObject(0).optString("html", "");
    if (StringUtils.isBlank(html)) {
      throw new IllegalArgumentException("The 'set_html' operation requires a non-empty 'html' value.");
    }
    UserSession userSession = openUserSession();
    Node tmpNode = null;
    try {
      Node parent = resolveNode(userSession.session(), parentFolderId);
      byte[] converted;
      try {
        tmpNode = createTempHtmlNode(parent, html, userSession.session());
        converted = onlyofficeEditorService.convertNodeContent(tmpNode, "docx", "html", getCurrentUserName());
      } catch (RepositoryException e) {
        throw repositoryFailure(e, parentFolderId, HTML_STAGING_FAILED_MSG);
      }
      if (converted == null || converted.length == 0) {
        throw new IllegalStateException(CONVERT_FAILED_MSG);
      }
      return importContent(parentFolderId, appendExtension(name, "docx"), converted);
    } finally {
      deleteQuietly(tmpNode);
      userSession.close();
    }
  }

  // ---------------------------------------------------------------------------
  // Operations parsing / JS emission helpers
  // ---------------------------------------------------------------------------

  private JSONArray parseOperations(String operations) {
    if (StringUtils.isBlank(operations)) {
      throw new IllegalArgumentException("The 'operations' parameter is mandatory: a JSON array string of operations, e.g. "
          + "[{\"type\":\"add_paragraph\",\"text\":\"Hello\"}].");
    }
    String trimmed = operations.trim();
    try {
      if (trimmed.startsWith("[")) {
        return new JSONArray(trimmed);
      }
      if (trimmed.startsWith("{")) {
        JSONObject obj = new JSONObject(trimmed);
        if (obj.has("operations")) {
          return obj.getJSONArray("operations");
        }
        JSONArray single = new JSONArray();
        single.put(obj);
        return single;
      }
    } catch (JSONException e) {
      throw new IllegalArgumentException("The 'operations' parameter is not valid JSON: " + e.getMessage());
    }
    throw new IllegalArgumentException("The 'operations' parameter must be a JSON array (or object) string.");
  }

  private JSONObject parseObject(String value, String paramName) {
    if (StringUtils.isBlank(value)) {
      throw new IllegalArgumentException("The '%s' parameter is mandatory: a JSON object string.".formatted(paramName));
    }
    try {
      return new JSONObject(value.trim());
    } catch (JSONException e) {
      throw new IllegalArgumentException("The '%s' parameter is not a valid JSON object: %s".formatted(paramName, e.getMessage()));
    }
  }

  private boolean containsHtmlOp(JSONArray ops) {
    for (int i = 0; i < ops.length(); i++) {
      String type = ops.getJSONObject(i).optString("type", "");
      if ("set_html".equals(type) || "append_html".equals(type)) {
        return true;
      }
    }
    return false;
  }

  private static String opType(JSONObject op) {
    String type = op.optString("type", "");
    if (StringUtils.isBlank(type)) {
      throw new IllegalArgumentException("Every operation must have a 'type'. Got: " + op);
    }
    return type;
  }

  private static IllegalArgumentException unsupportedOp(String type, String tool) {
    return new IllegalArgumentException("Unsupported operation '%s' for %s.".formatted(type, tool));
  }

  private static String requireString(JSONObject op, String field, String opName) {
    String value = op.optString(field, "");
    if (StringUtils.isBlank(value)) {
      throw new IllegalArgumentException("The '%s' operation requires a '%s' value.".formatted(opName, field));
    }
    return value;
  }

  /** Emits a JS string literal, escaping the value safely. */
  private static String jsString(String value) {
    String v = value == null ? "" : value;
    StringBuilder sb = new StringBuilder(v.length() + 2);
    sb.append('"');
    for (int i = 0; i < v.length(); i++) {
      char c = v.charAt(i);
      switch (c) {
        case '\\':
          sb.append("\\\\");
          break;
        case '"':
          sb.append("\\\"");
          break;
        case '\n':
          sb.append("\\n");
          break;
        case '\r':
          sb.append("\\r");
          break;
        case '\t':
          sb.append("\\t");
          break;
        case '<':
          sb.append("\\u003c");
          break;
        case '>':
          sb.append("\\u003e");
          break;
        default:
          if (c < 0x20) {
            sb.append(String.format("\\u%04x", (int) c));
          } else {
            sb.append(c);
          }
      }
    }
    sb.append('"');
    return sb.toString();
  }

  /** Emits a numeric literal for numbers, otherwise a JS string literal. */
  private static String jsValue(Object value) {
    if (value instanceof Number) {
      return value.toString();
    }
    if (value instanceof Boolean) {
      return value.toString();
    }
    return jsString(String.valueOf(value));
  }

  private static String jsStringArray(JSONArray array) {
    if (array == null || array.length() == 0) {
      return "[]";
    }
    StringBuilder sb = new StringBuilder("[");
    for (int i = 0; i < array.length(); i++) {
      if (i > 0) {
        sb.append(", ");
      }
      sb.append(jsString(String.valueOf(array.get(i))));
    }
    sb.append(']');
    return sb.toString();
  }

  private static String normalizeChartType(String chart) {
    String c = StringUtils.lowerCase(StringUtils.trimToEmpty(chart));
    switch (c) {
      case "line":
        return "line";
      case "pie":
        return "pie";
      case "column":
      case "bar":
      case "":
        return "bar";
      default:
        return c;
    }
  }

  /** Parses an A1 cell reference into a 0-based {row, col}. */
  private static int[] cellToRowCol(String cell) {
    String c = StringUtils.trimToEmpty(cell).toUpperCase(java.util.Locale.ROOT);
    int i = 0;
    int col = 0;
    while (i < c.length() && Character.isLetter(c.charAt(i))) {
      col = col * 26 + (c.charAt(i) - 'A' + 1);
      i++;
    }
    int row = 0;
    if (i < c.length()) {
      try {
        row = Integer.parseInt(c.substring(i));
      } catch (NumberFormatException e) {
        row = 1;
      }
    }
    return new int[] { Math.max(row - 1, 0), Math.max(col - 1, 0) };
  }

  private static int clamp(int value, int min, int max) {
    return Math.max(min, Math.min(max, value));
  }

  // ---------------------------------------------------------------------------
  // Image resolution (url via SSRF-guarded fetch, or a DMS document_id)
  // ---------------------------------------------------------------------------

  // Resolves the bytes of an image referenced by an add_image operation, in a
  // clear precedence order: (1) the op's explicit http(s) 'url', (2) the op's
  // explicit DMS 'document_id', (3) a per-op attachment reference, then (4) the
  // tool-level chat-attachment reference EVA injects (attachmentObjectType +
  // attachmentObjectId) when the user attaches an image in the chat. Sources 3
  // and 4 are read as the current user through the shared UploadToolUtils
  // resolver, so platform ACLs are enforced (an unreadable object throws).
  private byte[] resolveImageBytes(JSONObject op,
                                   Session session,
                                   String attachmentObjectType,
                                   String attachmentObjectId) throws IllegalAccessException, ObjectNotFoundException {
    String url = op.optString("url", "");
    String imageDocumentId = op.optString("document_id", op.optString("image_document_id", ""));
    // A per-op attachment reference overrides the tool-level one; either is the chat
    // attachment EVA injected. Resolve it up-front as a FALLBACK: EVA sometimes emits a
    // placeholder/invented url (e.g. https://example.com/...) alongside the real attached
    // image, and a bare url/document_id would otherwise shadow it and fail the whole edit.
    String objectType = StringUtils.defaultIfBlank(op.optString("attachment_object_type", ""), attachmentObjectType);
    String objectId = StringUtils.defaultIfBlank(op.optString("attachment_object_id", ""), attachmentObjectId);
    boolean hasAttachment = StringUtils.isNotBlank(objectId);
    if (StringUtils.isNotBlank(url)) {
      try {
        return UploadToolUtils.fetchUrl(url, MAX_IMAGE_BYTES, "image.png").bytes();
      } catch (RuntimeException e) {
        if (!hasAttachment) {
          throw e;
        }
        LOG.info("add_image url '{}' did not resolve ({}); using the attached image instead", url, e.getMessage());
      }
    } else if (StringUtils.isNotBlank(imageDocumentId)) {
      try {
        Node imageNode = resolveNode(session, imageDocumentId);
        return readNodeBytes(imageNode, imageDocumentId);
      } catch (IllegalAccessException | ObjectNotFoundException | RuntimeException e) {
        if (!hasAttachment) {
          throw e;
        }
        LOG.info("add_image document_id '{}' did not resolve ({}); using the attached image instead",
                 imageDocumentId,
                 e.getMessage());
      }
    }
    if (hasAttachment) {
      Identity aclIdentity = userAcl.getUserIdentity(getCurrentUserName());
      UploadToolUtils.FetchedContent fetched = UploadToolUtils.resolveImage(attachmentService,
                                                                            fileService,
                                                                            aclIdentity,
                                                                            new UploadToolUtils.ImageSource(null,
                                                                                                            null,
                                                                                                            objectType,
                                                                                                            objectId),
                                                                            MAX_IMAGE_BYTES);
      return fetched.bytes();
    }
    throw new IllegalArgumentException("An 'add_image' operation requires either a 'url' (http/https image), a "
        + "'document_id' (a DMS image file), or an attached image (attachment_object_type + attachment_object_id).");
  }

  private byte[] readNodeBytes(Node node, String documentId) throws IllegalAccessException {
    try {
      Node content = node.getNode("jcr:content");
      try (InputStream in = content.getProperty("jcr:data").getStream()) {
        return in.readAllBytes();
      }
    } catch (RepositoryException e) {
      throw unreadable(e, documentId);
    } catch (IOException e) {
      LOG.warn("The content of the document {} could not be read", documentId, e);
      throw new IllegalStateException(UNREADABLE_MSG.formatted(documentId));
    }
  }

  // ---------------------------------------------------------------------------
  // "Keep documents inside the space" (eXIP 7.3.0.51, US5)
  // ---------------------------------------------------------------------------

  /**
   * @return the space guard of the documents, which decides whether a
   *         document may leave its space
   */
  protected DocumentSpaceGuard getDocumentSpaceGuard() {
    return DocumentSpaceGuard.getInstance();
  }

  /**
   * Refuses, under "Keep documents inside the space", to store a document made
   * from a source document in a folder outside the source's space, as the
   * Documents copy decides ({@link DocumentFileService#checkCanCopyInto}),
   * before anything is written. The refusal is audited for the MCP channel and
   * thrown with its message code, before any of this tool's catch blocks could
   * turn it into another refusal.
   *
   * @param sourceId the source document's id
   * @param folderId the folder the produced document is stored in
   * @param action the action the refusal reports
   */
  private void checkCanCopyInto(String sourceId, String folderId, String action) throws IllegalAccessException,
                                                                                     ObjectNotFoundException {
    try {
      documentFileService.checkCanCopyInto(sourceId, folderId, getCurrentUserIdentityId(), action);
    } catch (DocumentSharingRefusedException e) {
      e.audit(getCurrentUserName(), DocumentSharingRefusedException.MCP_CHANNEL);
      throw e;
    }
  }

  /**
   * Refuses, under "Keep documents inside the space", an {@code add_image}
   * operation whose image is a document of a space keeping its documents
   * inside, when the document the image goes into lies outside that space:
   * into a new file, as the Documents copy decides on the folder the file is
   * stored in; into a new version of an edited document, as the space guard
   * decides on that document itself, whose folder its editor may not read.
   * An image is read as {@link #resolveImageBytes} reads it: by its document
   * id only when the operation gives no url, and a node the caller cannot
   * find or read, or one with no content of its own (a shortcut, a folder),
   * gives the attached image when there is one, its own failure otherwise;
   * that node's space is not decided, since nothing of it is read. A failure
   * while its content is streamed is the one case the tool would still
   * replace by the attached image after this check has decided. An image
   * given by a url or attached is no document of a space, and a spreadsheet
   * has no {@code add_image} operation.
   *
   * @param format the edited or created document's format
   * @param ops the operations of the call
   * @param session the caller's session
   * @param target the edited document, null when a new file is created
   * @param parentFolderId the folder a new file is stored in
   * @param attachmentObjectId the tool-level attachment object id, if any
   */
  private void checkImagesStayInTheirSpace(String format,
                                           JSONArray ops,
                                           Session session,
                                           Node target,
                                           String parentFolderId,
                                           String attachmentObjectId) throws IllegalAccessException,
                                                                      ObjectNotFoundException {
    if ("xlsx".equals(format)) {
      return;
    }
    for (int i = 0; i < ops.length(); i++) {
      JSONObject op = ops.getJSONObject(i);
      String imageDocumentId = op.optString("document_id", op.optString("image_document_id", ""));
      if (!ADD_IMAGE_TYPE.equals(op.optString("type", "")) || StringUtils.isNotBlank(op.optString("url", ""))
          || StringUtils.isBlank(imageDocumentId)) {
        continue;
      }
      boolean hasAttachment = StringUtils.isNotBlank(StringUtils.defaultIfBlank(op.optString("attachment_object_id", ""),
                                                                                attachmentObjectId));
      Node image;
      try {
        image = resolveNode(session, imageDocumentId);
        // where readNodeBytes reads the image: a node with no content, a shortcut or a folder, is never read
        image.getNode("jcr:content").getProperty("jcr:data");
      } catch (RepositoryException e) {
        if (!hasAttachment) {
          throw unreadable(e, imageDocumentId);
        }
        continue;
      } catch (IllegalAccessException | ObjectNotFoundException | RuntimeException e) {
        if (!hasAttachment) {
          throw e;
        }
        continue;
      }
      if (target == null) {
        checkCanCopyInto(imageDocumentId, parentFolderId, ADD_IMAGE_ACTION);
      } else {
        checkCanLeaveSpace(image, target, imageDocumentId);
      }
    }
  }

  /**
   * Refuses, under "Keep documents inside the space", an image of a space
   * keeping its documents inside added to a document outside that space, as
   * the space guard decides on the two documents. The refusal is audited for
   * the MCP channel.
   *
   * @param image the image's document
   * @param target the document the image is added to
   * @param imageDocumentId the image's document id, named when the decision
   *          cannot be read
   */
  private void checkCanLeaveSpace(Node image, Node target, String imageDocumentId) throws IllegalAccessException {
    try {
      getDocumentSpaceGuard().checkCanLeaveSpace(image, target, ADD_IMAGE_ACTION);
    } catch (DocumentKeptInsideRefusedException e) {
      e.audit(getCurrentUserName(), DocumentSharingRefusedException.MCP_CHANNEL);
      throw e;
    } catch (RepositoryException e) {
      throw unreadable(e, imageDocumentId);
    }
  }

  // ---------------------------------------------------------------------------
  // User session / node resolution (acts as the user, ACL enforced)
  // ---------------------------------------------------------------------------

  protected UserSession openUserSession() {
    Identity aclIdentity = userAcl.getUserIdentity(getCurrentUserName());
    if (aclIdentity == null) {
      throw new IllegalStateException("Cannot resolve the current user identity, so no document can be accessed.");
    }
    SessionProvider provider = OfficeDocumentsThumbnailPlugin.getUserSessionProvider(repositoryService, aclIdentity);
    try {
      ManageableRepository repository = repositoryService.getCurrentRepository();
      String workspace = repository.getConfiguration().getDefaultWorkspaceName();
      Session session = provider.getSession(workspace, repository);
      return new UserSession(provider, session);
    } catch (RepositoryException e) {
      provider.close();
      LOG.warn("Could not open a JCR session for the current user", e);
      throw new IllegalStateException("Could not open a session for the current user, so no document can be accessed.");
    }
  }

  private Node resolveNode(Session session, String documentId) throws IllegalAccessException, ObjectNotFoundException {
    try {
      Node node = session.getNodeByUUID(documentId);
      // a document in the trash is read by the platform administrators only: it is answered as a missing one
      if (TrashedDocumentAccess.isHiddenInTrash(trashService, node, userAcl.getUserIdentity(getCurrentUserName()))) {
        throw new ItemNotFoundException(documentId);
      }
      return node;
    } catch (ItemNotFoundException e) {
      throw new ObjectNotFoundException("No document found with id %s. Verify the id (it must be a JCR uuid)."
          .formatted(documentId));
    } catch (AccessDeniedException e) {
      throw new IllegalAccessException("You are not allowed to access the document %s.".formatted(documentId));
    } catch (RepositoryException e) {
      throw unreadable(e, documentId);
    }
  }

  /**
   * Words a failure of the repository on a document for the caller, who gets
   * a fixed text: the repository's own message holds internal details and goes
   * to the server log only.
   *
   * @param e the failure of the repository
   * @param documentId the id of the document it failed on
   * @return the failure the caller gets, as the document could not be read
   * @throws IllegalAccessException when the repository refused the access
   */
  private IllegalStateException unreadable(RepositoryException e, String documentId) throws IllegalAccessException {
    return repositoryFailure(e, documentId, UNREADABLE_MSG.formatted(documentId));
  }

  /**
   * Words a failure of the repository on a document for the caller, who gets
   * the refusal for a refused access, and the given text for any other
   * failure; the repository's own message goes to the server log only.
   *
   * @param e the failure of the repository
   * @param documentId the id of the document it failed on
   * @param failureMessage what the caller gets for a failure other than a refused access
   * @return the failure the caller gets
   * @throws IllegalAccessException when the repository refused the access
   */
  private IllegalStateException repositoryFailure(RepositoryException e,
                                                  String documentId,
                                                  String failureMessage) throws IllegalAccessException {
    if (e instanceof AccessDeniedException) {
      LOG.debug("The access to the document {} was refused", documentId, e);
      throw new IllegalAccessException(ACCESS_REFUSED_MSG.formatted(documentId));
    }
    LOG.warn("The repository failed on the document {}", documentId, e);
    return new IllegalStateException(failureMessage);
  }

  private Node createTempHtmlNode(Node parent, String content, Session session) throws RepositoryException {
    String tmpName = "eva-onlyoffice-tmp-" + UUID.randomUUID() + ".html";
    Node file = parent.addNode(tmpName, "nt:file");
    if (!file.isNodeType("mix:referenceable")) {
      file.addMixin("mix:referenceable");
    }
    Node resource = file.addNode("jcr:content", "nt:resource");
    resource.setProperty("jcr:mimeType", "text/html");
    resource.setProperty("jcr:data",
                         session.getValueFactory().createValue(new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8))));
    resource.setProperty("jcr:lastModified", Calendar.getInstance());
    session.save();
    return file;
  }

  private void deleteQuietly(Node node) {
    if (node == null) {
      return;
    }
    try {
      Session session = node.getSession();
      node.remove();
      session.save();
    } catch (Exception e) {
      LOG.warn("Could not delete the temporary conversion node", e);
    }
  }

  private String nodeTitleOrName(Node node) {
    try {
      if (node.hasProperty("exo:title")) {
        return node.getProperty("exo:title").getString();
      }
      return URLDecoder.decode(node.getName(), StandardCharsets.UTF_8);
    } catch (RepositoryException e) {
      try {
        return node.getName();
      } catch (RepositoryException re) {
        return "document";
      }
    }
  }

  private String parentFolderIdOf(Node node, String documentId, String folderParameter) {
    try {
      Node parent = node.getParent();
      if (parent.isNodeType("mix:referenceable")) {
        return parent.getUUID();
      }
    } catch (RepositoryException e) {
      LOG.debug("Could not resolve the parent folder of node {}", documentId, e);
    }
    throw new IllegalArgumentException(("Could not determine the source folder of document %s; pass '%s' "
        + "explicitly to choose where the result is stored.").formatted(documentId, folderParameter));
  }

  /**
   * Tells whether the caller may be given the path and the parent folder id of
   * the document: the same decision as the editor configuration. A caller who
   * may not browse the folder gets neither.
   */
  private boolean canShowLocation(Node node, String documentId) {
    try {
      return onlyofficeEditorService.canAccessDocumentLocation(node, getCurrentUserName());
    } catch (RepositoryException e) {
      LOG.debug("Could not check the location access of node {}", documentId, e);
      return false;
    }
  }

  private OfficeDocumentModel toModelFromNode(Node node, String documentId) {
    String path = "";
    String mimeType = "application/octet-stream";
    String parentFolderId = null;
    boolean locationAllowed = canShowLocation(node, documentId);
    try {
      path = locationAllowed ? node.getPath() : "";
    } catch (RepositoryException e) {
      LOG.debug("Could not read path of node {}", documentId, e);
    }
    try {
      mimeType = node.getNode("jcr:content").getProperty("jcr:mimeType").getString();
    } catch (RepositoryException e) {
      LOG.debug("Could not read mime type of node {}", documentId, e);
    }
    try {
      Node parent = locationAllowed ? node.getParent() : null;
      if (parent != null && parent.isNodeType("mix:referenceable")) {
        parentFolderId = parent.getUUID();
      }
    } catch (Exception e) {
      LOG.debug("Could not read parent of node {}", documentId, e);
    }
    return new OfficeDocumentModel(documentId,
                                   nodeTitleOrName(node),
                                   path,
                                   FILE_URL_FORMAT.formatted(documentId),
                                   parentFolderId,
                                   mimeType);
  }

  // ---------------------------------------------------------------------------
  // Storage (Documents import path, reused from the Documents add-on)
  // ---------------------------------------------------------------------------

  /**
   * Stores a produced document in the given folder or, when none is given, in
   * the folder of its source document. A caller who may not browse the source
   * folder gets the stored document without its path and parent folder id, as
   * for the source document itself.
   */
  private OfficeDocumentModel importNextToSource(Node source,
                                                 String sourceId,
                                                 String folderId,
                                                 String folderParameter,
                                                 String fileName,
                                                 byte[] bytes) throws IllegalAccessException, ObjectNotFoundException {
    if (StringUtils.isNotBlank(folderId)) {
      return importContent(folderId, fileName, bytes);
    }
    String sourceFolderId = parentFolderIdOf(source, sourceId, folderParameter);
    if (canShowLocation(source, sourceId)) {
      return importContent(sourceFolderId, fileName, bytes, true);
    }
    // a refusal or a failure of the store names the folder, its space or its
    // owner: the caller who may not browse that folder gets none of them
    OfficeDocumentModel stored;
    try {
      stored = importContent(sourceFolderId, fileName, bytes, false);
    } catch (IllegalAccessException _) {
      throw new IllegalAccessException(HIDDEN_FOLDER_STORE_FAILED_MSG.formatted(folderParameter));
    } catch (ObjectNotFoundException _) {
      throw new ObjectNotFoundException(HIDDEN_FOLDER_STORE_FAILED_MSG.formatted(folderParameter));
    } catch (IllegalStateException _) {
      throw new IllegalStateException(HIDDEN_FOLDER_STORE_FAILED_MSG.formatted(folderParameter));
    }
    if (stored == null) {
      throw new IllegalStateException(("The document '%s' was created and is being stored in the background, next to its "
          + "source document. Search it by name in a few seconds to retrieve it.").formatted(sanitizeFileName(fileName)));
    }
    return stored;
  }

  private OfficeDocumentModel importContent(String parentFolderId,
                                            String fileName,
                                            byte[] bytes) throws IllegalAccessException, ObjectNotFoundException {
    return importContent(parentFolderId, fileName, bytes, true);
  }

  private OfficeDocumentModel importContent(String parentFolderId,
                                            String fileName,
                                            byte[] bytes,
                                            boolean showLocation) throws IllegalAccessException, ObjectNotFoundException {
    if (bytes == null || bytes.length == 0) {
      throw new IllegalArgumentException("The produced document is empty; there is nothing to store.");
    }
    String entryName = sanitizeFileName(fileName);
    // The Documents import skips macOS metadata names, so such a document would never be stored.
    if (isMacOsMetadata(entryName)) {
      throw new IllegalArgumentException(("The document name '%s' is a macOS metadata name (.DS_Store, a name starting with '._',"
          + " or __MACOSX), which Documents does not store. Ask the user for another name for the new document, or, when the"
          + " name comes from a source document, to rename that document first.").formatted(entryName));
    }
    try {
      return storeContent(parentFolderId, entryName, bytes, showLocation);
    } catch (IllegalAccessException e) {
      // the Documents service's own refusal holds internal details: it goes to the log only
      LOG.debug("The store of a document in the folder {} was refused", parentFolderId, e);
      throw new IllegalAccessException(ACCESS_REFUSED_MSG.formatted(parentFolderId));
    }
  }

  private OfficeDocumentModel storeContent(String parentFolderId,
                                           String entryName,
                                           byte[] bytes,
                                           boolean showLocation) throws IllegalAccessException, ObjectNotFoundException {
    getNode(parentFolderId);
    String ownerId = String.valueOf(getOwnerId(parentFolderId));
    long userIdentityId = getCurrentUserIdentityId();
    Set<String> beforeFileIds = currentChildFileIds(parentFolderId);
    String uploadId = null;
    try {
      uploadId = materializeUpload(zipSingleEntry(entryName, bytes), entryName + ".zip");
      documentFileService.importFiles(ownerId,
                                      parentFolderId,
                                      null,
                                      uploadId,
                                      "duplicate",
                                      getCurrentUserAclIdentity(),
                                      userIdentityId);
      uploadId = null;
    } catch (IllegalAccessException e) {
      throw e;
    } catch (Exception e) {
      LOG.warn("The document '{}' could not be stored in the folder {}", entryName, parentFolderId, e);
      throw new IllegalStateException("Could not store the document '%s'.".formatted(entryName));
    } finally {
      if (uploadId != null) {
        releaseUpload(uploadId);
      }
    }
    return findImportedDocument(parentFolderId, entryName, beforeFileIds, showLocation);
  }

  private OfficeDocumentModel findImportedDocument(String parentFolderId,
                                                   String fileName,
                                                   Set<String> beforeFileIds,
                                                   boolean showLocation) throws ObjectNotFoundException,
                                                                              IllegalAccessException {
    for (int attempt = 0; attempt < IMPORT_POLL_MAX_ATTEMPTS; attempt++) {
      OfficeDocumentModel match = resolveAddedChildFile(parentFolderId, beforeFileIds, showLocation);
      if (match != null) {
        return match;
      }
      waitBeforeNextPoll();
    }
    if (!showLocation) {
      // the caller words the delay without naming the folder
      return null;
    }
    throw new IllegalStateException(("The document '%s' was created and is being stored in the background. "
        + "Call get_documents_by_folder_id on folder %s in a few seconds to retrieve it.")
        .formatted(fileName, parentFolderId));
  }

  private Set<String> currentChildFileIds(String folderId) throws ObjectNotFoundException, IllegalAccessException {
    DocumentFolderFilter filter = new DocumentFolderFilter(folderId, null, null, null);
    return documentFileService.getFolderChildNodes(filter, 0, IMPORT_POLL_PAGE_SIZE, getCurrentUserIdentityId())
                              .stream()
                              .filter(FileNode.class::isInstance)
                              .map(AbstractNode::getId)
                              .collect(Collectors.toSet());
  }

  private OfficeDocumentModel resolveAddedChildFile(String folderId,
                                                    Set<String> beforeFileIds,
                                                    boolean showLocation) throws ObjectNotFoundException,
                                                                               IllegalAccessException {
    DocumentFolderFilter filter = new DocumentFolderFilter(folderId, null, null, null);
    List<AbstractNode> children = documentFileService.getFolderChildNodes(filter,
                                                                          0,
                                                                          IMPORT_POLL_PAGE_SIZE,
                                                                          getCurrentUserIdentityId());
    return children.stream()
                   .filter(FileNode.class::isInstance)
                   .map(FileNode.class::cast)
                   .filter(file -> !beforeFileIds.contains(file.getId()))
                   .reduce((first, second) -> second)
                   .map(file -> showLocation ? toModel(file) : toModelWithoutLocation(file))
                   .orElse(null);
  }

  private OfficeDocumentModel toModel(FileNode fileNode) {
    return new OfficeDocumentModel(fileNode.getId(),
                                   fileNode.getName(),
                                   fileNode.getPath(),
                                   FILE_URL_FORMAT.formatted(fileNode.getId()),
                                   fileNode.getParentFolderId(),
                                   fileNode.getMimeType());
  }

  private OfficeDocumentModel toModelWithoutLocation(FileNode fileNode) {
    return new OfficeDocumentModel(fileNode.getId(),
                                   fileNode.getName(),
                                   "",
                                   FILE_URL_FORMAT.formatted(fileNode.getId()),
                                   null,
                                   fileNode.getMimeType());
  }

  protected void waitBeforeNextPoll() {
    sleepQuietly(IMPORT_POLL_INTERVAL_MS);
  }

  protected String materializeUpload(byte[] zipBytes, String zipName) {
    return UploadToolUtils.materialize(uploadService, zipBytes, zipName, "application/zip");
  }

  protected void releaseUpload(String uploadId) {
    UploadToolUtils.release(uploadService, uploadId);
  }

  private AbstractNode getNode(String documentId) throws IllegalAccessException, ObjectNotFoundException {
    return documentFileService.getDocumentById(documentId, getCurrentUserName());
  }

  private long getOwnerId(String folderId) {
    return documentFileService.getRootFolderOwnerId(folderId);
  }

  private long getCurrentUserIdentityId() {
    return identityManager.getOrCreateUserIdentity(getCurrentUserName()).getIdentityId();
  }

  // ---------------------------------------------------------------------------
  // Small helpers
  // ---------------------------------------------------------------------------

  private static String appendExtension(String name, String type) {
    String base = StringUtils.trimToEmpty(name);
    String suffix = "." + type;
    if (StringUtils.endsWithIgnoreCase(base, suffix)) {
      base = base.substring(0, base.length() - suffix.length());
    }
    return base + suffix;
  }

  private static String stripExtension(String name) {
    if (StringUtils.isBlank(name)) {
      return "document";
    }
    int dot = name.lastIndexOf('.');
    return dot > 0 ? name.substring(0, dot) : name;
  }

  private static String extensionOf(String name) {
    if (StringUtils.isBlank(name)) {
      return "docx";
    }
    int dot = name.lastIndexOf('.');
    return dot > 0 && dot < name.length() - 1 ? name.substring(dot + 1).toLowerCase(java.util.Locale.ROOT) : "docx";
  }

  private static String normalizeExtension(String type) {
    String t = StringUtils.lowerCase(StringUtils.trimToEmpty(type));
    if (t.startsWith(".")) {
      t = t.substring(1);
    }
    if (StringUtils.isBlank(t)) {
      throw new IllegalArgumentException("The target format is empty.");
    }
    return t;
  }

  private static byte[] zipSingleEntry(String entryName, byte[] content) {
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(output)) {
      zip.putNextEntry(new ZipEntry(entryName));
      zip.write(content);
      zip.closeEntry();
    } catch (IOException e) {
      throw new IllegalStateException("Could not package the document content: " + e.getMessage());
    }
    return output.toByteArray();
  }

  private static String sanitizeFileName(String fileName) {
    String cleaned = StringUtils.trimToEmpty(fileName).replaceAll("[/\\\\]", "_");
    return cleaned.isEmpty() ? "document" : cleaned;
  }

  private static void sleepQuietly(long millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  /**
   * Holds a user {@link SessionProvider} and its opened {@link Session}; closing
   * it releases the provider.
   */
  protected static final class UserSession {

    private final SessionProvider provider;

    private final Session         session;

    protected UserSession(SessionProvider provider, Session session) {
      this.provider = provider;
      this.session = session;
    }

    protected Session session() {
      return session;
    }

    protected void close() {
      if (provider != null) {
        provider.close();
      }
    }
  }

}
