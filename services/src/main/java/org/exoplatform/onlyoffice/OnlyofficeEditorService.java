/*
 * Copyright (C) 2003-2018 eXo Platform SAS.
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
package org.exoplatform.onlyoffice;

import java.util.List;
import java.util.Map;

import javax.jcr.Node;
import javax.jcr.RepositoryException;

import org.exoplatform.container.component.ComponentPlugin;
import org.exoplatform.onlyoffice.Config.Editor;
import org.exoplatform.onlyoffice.constant.DocumentServerOperation;
import org.exoplatform.services.organization.User;

/**
 * Created by The eXo Platform SAS.
 *
 * @author <a href="mailto:pnedonosko@exoplatform.com">Peter Nedonosko</a>
 * @version $Id: CloudDriveService.java 00000 Feb 14, 2013 pnedonosko $
 */
public interface OnlyofficeEditorService {

  /** The edit mode. */
  static String EDIT_MODE            = "edit";

  /** The view mode. */
  static String VIEW_MODE            = "view";
  static String FILLFORM_MODE            = "fillform";

  /** The editor opened event. */
  static String EDITOR_OPENED_EVENT  = "exo.onlyoffice.editor.opened";

  /** The editor closed event. */
  static String EDITOR_CLOSED_EVENT  = "exo.onlyoffice.editor.closed";

  /** The editor saved event. */
  static String EDITOR_SAVED_EVENT   = "exo.onlyoffice.editor.saved";

  /** The editor version event. */
  static String EDITOR_VERSION_EVENT = "exo.onlyoffice.editor.version";

  /** The editor error event. */
  static String EDITOR_ERROR_EVENT   = "exo.onlyoffice.editor.error";

  /**
   * Resolve the mode the editor page opens a document in. An anonymous visitor
   * (no user, a public site's page) can only view a document, whatever mode
   * the link asks for; a user gets the requested mode.
   *
   * @param userId the user opening the document, <code>null</code> for an
   *          anonymous visitor
   * @param requestedMode the mode the link asks for, may be <code>null</code>
   * @return {@link #VIEW_MODE} for an anonymous visitor, the requested mode
   *         otherwise
   */
  static String resolveMode(String userId, String requestedMode) {
    return userId == null ? VIEW_MODE : requestedMode;
  }

  /**
   * Return existing editor configuration for given user and node. If editor not
   * open for given node or user then <code>null</code> will be returned. If
   * user not valid then OnlyofficeEditorException will be thrown.
   *
   * @param userId {@link String}
   * @param workspace {@link String}
   * @param path {@link String}
   * @return {@link Config} or <code>null</code>
   * @throws OnlyofficeEditorException the onlyoffice editor exception
   * @throws RepositoryException the repository exception
   */
  Config getEditor(String userId, String workspace, String path) throws OnlyofficeEditorException, RepositoryException;

  /**
   * Return existing editor for given temporal key. If editor or user not found
   * then <code>null</code> will be returned. If user not valid then
   * OnlyofficeEditorException will be thrown.
   *
   * @param userId the user id
   * @param key the key, see {@link #getEditor(String, String, String)}
   * @return the editor by key
   * @throws OnlyofficeEditorException the onlyoffice editor exception
   * @throws RepositoryException the repository exception
   */
  Config getEditorByKey(String userId, String key) throws OnlyofficeEditorException, RepositoryException;

  /**
   * Create an editor configuration for given user and node.
   *
   * @param userSchema the schema
   * @param userHost the host
   * @param userPost the user post
   * @param userId {@link String}
   * @param workspace {@link String}
   * @param docId {@link String} a document reference in the workspace, see
   *          {@link #initDocument(String, String)}
   * @return {@link Config} instance in case of successful creation or
   *         <code>null</code> if local file type not supported.
   * @throws OnlyofficeEditorException if editor exception happened
   * @throws RepositoryException if storage exception happened
   */
  Config createEditor(String userSchema,
                      String userHost,
                      int userPost,
                      String userId,
                      String workspace,
                      String docId, String mode) throws OnlyofficeEditorException, RepositoryException;

  /**
   * Creates the viewer.
   *
   * @param userSchema the user schema
   * @param userHost the user host
   * @param userPost the user post
   * @param userId the user id
   * @param workspace the workspace
   * @param docId the doc id
   * @return the config
   * @throws OnlyofficeEditorException the onlyoffice editor exception
   * @throws RepositoryException the repository exception
   */
  Config createViewer(String userSchema,
                      String userHost,
                      int userPost,
                      String userId,
                      String workspace,
                      String docId) throws OnlyofficeEditorException, RepositoryException;

  /**
   * Update a configuration associated with given DocumentStatus 
   * instance. 
   * This operation will close the editor and it will not be usable after that.
   * 
   * @param status {@link DocumentStatus}
   * @throws OnlyofficeEditorException if editor exception happened
   * @throws RepositoryException if storage exception happened
   */
  void updateDocument(DocumentStatus status) throws OnlyofficeEditorException, RepositoryException;

  /**
   * Inits the document and returns an ID for use within editors. Node may be
   * saved by this method if ID generation will be required, in this case it
   * should be allowed to edit the node (not locked and user has write
   * permissions).
   *
   * @param node the node of the document
   * @return the string with document ID for use within editors
   * @throws RepositoryException the repository exception
   */
  String initDocument(Node node) throws RepositoryException;

  /**
   * Inits the document and returns an ID for use within editors. Node will be
   * saved by this method.
   *
   * @param workspace the workspace
   * @param path the path
   * @return the string
   * @throws OnlyofficeEditorException the onlyoffice editor exception
   * @throws RepositoryException the repository exception
   */
  String initDocument(String workspace, String path) throws OnlyofficeEditorException, RepositoryException;

  /**
   * Gets the editor page URL for opening at Platform server.
   *
   * @param node the node
   * @param scheme the scheme
   * @param host the host
   * @param port the port
   * @return the editor link
   * @throws EditorLinkNotFoundException the editor link not found exceptions
   * @throws RepositoryException the repository exception
   */
  public String getEditorLink(Node node, String scheme, String host, int port) throws RepositoryException,
                                                                               EditorLinkNotFoundException;

  /**
   * Gets the document node by its path and optionally a repository workspace.
   * A shortcut is followed to its document.
   *
   * @param workspace the workspace, can be <code>null</code>, then a default
   *          one will be used
   * @param path the path of a document
   * @return the document or <code>null</code> if nothing found, which is the
   *         answer for a document in the trash unless the current user is a
   *         platform administrator
   * @throws RepositoryException the repository exception
   * @throws BadParameterException the bad parameter exeption
   */
  Node getDocument(String workspace, String path) throws RepositoryException, BadParameterException;

  /**
   * Get file content.
   *
   * @param userId {@link String}
   * @param fileKey {@link String}
   * @return {@link DocumentContent}
   * @throws OnlyofficeEditorException the onlyoffice editor exception
   * @throws RepositoryException the repository exception
   */
  DocumentContent getContent(String userId, String fileKey) throws OnlyofficeEditorException, RepositoryException;

  /**
   * Check does given host can download document content by this service. It's
   * optional feature, configurable and allow only configured Document server by
   * default.
   * 
   * @param hostName {@link String}
   * @return <code>true</code> if client host with given name can download
   *         document content, <code>false</code> otherwise.
   */
  boolean canDownloadBy(String hostName);

  /**
   * Local state of editing document.
   *
   * @param userId {@link String}
   * @param fileKey {@link String}
   * @return {@link ChangeState}
   * @throws OnlyofficeEditorException the onlyoffice editor exception
   */
  ChangeState getState(String userId, String fileKey) throws OnlyofficeEditorException;

  /**
   * Add listener to the service.
   *
   * @param listener the listener
   */
  void addListener(OnlyofficeEditorListener listener);

  /**
   * Remove listener from the service.
   *
   * @param listener the listener
   */
  void removeListener(OnlyofficeEditorListener listener);

  /**
   * Adds DocumentTypePlugin to the service to check mimetypes of documents.
   * 
   * @param plugin - the plugin to be added
   */
  void addTypePlugin(ComponentPlugin plugin);

  /**
   *get the list of versions of the document with the given id.
   *
   * @param  workspace the workspace
   * @param docId the document id
   * @param itemParPage the versions par page
   * @param pageNum the page number to load
   * @return list of versions for node
   * @throws Exception the exception
   */
  List<Version> getVersions(String workspace, String docId, int itemParPage, int pageNum) throws Exception;

  /**
   * Checks if the node isn't locked and can be edited by the current user.
   *
   * @param node the node
   * @return true, if the current user can edit the node
   * @throws RepositoryException the repository exeption
   */
  boolean canEditDocument(Node node) throws RepositoryException;

  /**
   * Gets the document ID for given node. It will return an ID for use within an
   * editor, otherwise <code>null</code> will be returned.
   *
   * @param node the node
   * @return the document ID or <code>null</code>
   * @throws DocumentNotFoundException the document not found exception
   * @throws RepositoryException the repository exception
   * @see #initDocument(String, String)
   * @see #canEditDocument(Node)
   */
  String getDocumentId(Node node) throws DocumentNotFoundException, RepositoryException;

  /**
   * Checks if the node has compatible mime-types.
   *
   * @param node the node
   * @return true, if the node mime-types are supported
   * @throws RepositoryException the repository exeption
   */
  boolean isDocumentMimeSupported(Node node) throws RepositoryException;

  /**
   * Gets the document node by its id and optionally a repository workspace.
   *
   * @param workspace the workspace, can be <code>null</code>, then a default
   *          one will be used
   * @param uuid the id of a document
   * @return the document or <code>null</code> if nothing found
   * @throws DocumentNotFoundException the document not found exception
   * @throws RepositoryException the repository exception
   */
  Node getDocumentById(String workspace, String uuid) throws RepositoryException, DocumentNotFoundException;

  /**
   * Gives the content of a document, or of one of its versions, by its id,
   * read with the session of the caller, with the name it is downloaded as.
   *
   * @param workspace the workspace
   * @param fileId the id of the document or of one of its versions
   * @return {@link DocumentContent} the content, with its type and its name
   * @throws IllegalAccessException a
   *           {@link org.exoplatform.services.cms.documents.security.DocumentKeptInsideRefusedException}
   *           with the code {@code documents.space.keptInside.download} when
   *           the document lies in a space keeping its documents inside,
   *           decided before its content is read and before the suspension of
   *           downloads; otherwise when the download is suspended by the
   *           administrator
   * @throws OnlyofficeEditorException when the content cannot be read, a
   *           {@link DocumentNotFoundException} when the document does not
   *           exist, is not a file, or cannot be read by the caller
   */
  DocumentContent getDocumentContent(String workspace,
                                     String fileId) throws IllegalAccessException, OnlyofficeEditorException;

  /**
   * Builds status object based on params. Obtains the config
   *
   * @param userId the userId
   * @param key the key
   * @param coEdited the coEdited
   * @param forcesaved the forceSaved
   * @param comment the comment
   * @param contentUrl the contentUrl
   */
  void downloadVersion(String userId, String key, boolean coEdited, boolean forcesaved, String comment, String contentUrl);

  /**
   * Gets the last modifier userId.
   * 
   * @param key the key
   * @return the editor user
   */
  Editor.User getLastModifier(String key);

  /**
   * Sets the last modifier userId.
   * 
   * @param key the key
   * @param userId the userId
   */
  void setLastModifier(String key, String userId);

  /**
   * Forces saving a document on document server.
   * 
   * @param userId the userId
   * @param key the key
   * @param download the download
   * @param coEdit the coedit
   * @param forcesaved the forcesaved
   * @param comment the comment
   */
  void forceSave(String userId, String key, boolean download, boolean coEdit, boolean forcesaved, String comment);

  /**
   * Gets a user.
   * 
   * @param key the key
   * @param userId the userId
   * @return the user
   */
  Editor.User getUser(String key, String userId);

  /**
   * Validates the JWT token received from the document server as a download
   * token.
   * 
   * @param token the token
   * @param key the document key
   * @return true, if the token is correct, false otherwise
   */
  /* @deprecated use validateToken(String, String, DocumentServerOperation), which checks the token's purpose; since 7.3.x, for removal */
  @Deprecated(forRemoval = true)
  boolean validateToken(String token, String key);

  /**
   * Validates a JWT token received from the document server on an endpoint of
   * the given purpose. A token without a usable secret, unsigned, expired, of
   * another purpose or for another document key is refused.
   *
   * A token that names its document by {@code payload.key} is accepted. A
   * download token that names the file it fetches by URL, as the Document
   * Server's own do, is not accepted here: the content endpoint validates it
   * with {@link #validateDownloadToken(String, String, String)}, which binds it
   * to the user and key of the request's path.
   *
   * @param token the token, may be null
   * @param key the document key the endpoint was called for
   * @param operation the purpose of the endpoint,
   *          {@link DocumentServerOperation#DOWNLOAD} for a file fetch. This
   *          checks the token only: a callback, whose body is acted on, is
   *          validated by {@link #validateCallback(String, String, String)}
   * @return true, if the token is valid for that purpose and key
   */
  boolean validateToken(String token, String key, DocumentServerOperation operation);

  /**
   * Validates the JWT token received from the document server on the content
   * endpoint, {@code /onlyoffice/editor/content/{userId}/{key}}. A token
   * without a usable secret, unsigned, expired or of another purpose is
   * refused, and so is a token signed for the URL of another user, of another
   * document key or of another endpoint, even one whose URL ends with the key:
   * the last segments of the path of the URL it names are those of this
   * endpoint for that user and key. The host is not compared.
   *
   * @param token the token, may be null
   * @param userId the user of the endpoint's path
   * @param key the document key of the endpoint's path
   * @return true, if the token is a valid download token for that user and key
   */
  boolean validateDownloadToken(String token, String userId, String key);

  /**
   * Validates a save or status callback received from the document server:
   * a callback token for the document key whose signed payload is the
   * callback body.
   *
   * @param token the token of the Authorization header, may be null
   * @param key the document key the endpoint was called for
   * @param body the callback body
   * @return true, if the callback can be acted on
   */
  boolean validateCallback(String token, String key, String body);

  /**
   * Updates title of a document.
   * 
   * @param workspace the workspace
   * @param docId the docId
   * @param title the title
   * @param userId the userId
   */
  void updateTitle(String workspace, String docId, String title, String userId);

  /**
   * Gets the user.
   *
   * @param username the username
   * @return the user
   * @throws OnlyofficeEditorException the onlyoffice editor exception
   */
  User getUser(String username) throws OnlyofficeEditorException;

  /**
   * Adds file preferences (path to symlink)
   * @param node the node
   * @param userId the userId
   * @param path the path
   * @throws RepositoryException the repository exception
   */
  void addFilePreferences(Node node, String userId, String path) throws RepositoryException;

  String getDocumentServiceSecret();

  /**
   * Checks if the document is opened for edition by multiple users
   * @param key Document key
   * @return Boolean true if the document is opened for edition by multiple users
   */
  boolean isDocumentCoedited(String key);

  /**
   * Convert the provided node to PDF file
   * @param node Document node
   * @param userId user name
   * @return binary content of the PDF
   */
  byte[] convertNodeContentToPdf(Node node, String userId) throws RepositoryException;

  /**
   * Convert the provided node to requested format
   * @param node Document node
   * @param format output content format
   * @param originalFileType input content format
   * @param userId user name
   * @return binary content of the PDF
   */

  byte[] convertNodeContent(Node node, String format, String originalFileType, String userId);

  /**
   * Runs an ONLYOFFICE Document Server <b>Document Builder</b> script and returns
   * the produced native office file (docx / xlsx / pptx / pdf) bytes. This is the
   * single, shared, security-critical primitive used by the office MCP tools to
   * both CREATE ({@code builder.CreateFile}) and MODIFY ({@code builder.OpenFile})
   * documents.
   * <p>
   * <b>Trust model.</b> The script and every referenced asset (the existing file
   * being modified, images) are staged in an in-memory, single-use registry and
   * served to the (remote) Document Server through the SAME host-restricted
   * ({@code canDownloadBy}) and JWT-guarded ({@code validateToken})
   * {@code /onlyoffice/editor/content/{userId}/{key}} endpoint used for
   * editing/conversion, at URLs built from {@code exo.base.url} (never a request
   * host). Keys are unguessable, entries are removed on first fetch and expire
   * after {@value OnlyofficeEditorServiceImpl#DOCBUILDER_ASSET_TTL_MS} ms; there
   * is no path traversal (keys are opaque) and no new / unauthenticated file
   * endpoint. The Document Server signs its own {@code Authorization} header when
   * it fetches the script URL; in-script asset URLs (which the server fetches
   * without a header) carry a signed {@code token} query parameter that
   * {@code validateToken} accepts.
   * <p>
   * The script must reference each asset by an {@code @@ASSET:<name>@@}
   * placeholder (matching a key of {@code assets}); every placeholder is replaced
   * with the asset's short-lived, token-guarded URL before the script is run.
   *
   * @param scriptBody the Document Builder script, referencing assets by
   *          {@code @@ASSET:<name>@@} placeholders
   * @param assets the assets referenced by the script (name to bytes); may be
   *          {@code null} or empty for a pure CREATE script
   * @param outputFormat the produced format, e.g. {@code docx}, {@code xlsx},
   *          {@code pptx}, {@code pdf} (used for error messages)
   * @param outputName the {@code builder.SaveFile} output name to download from
   *          the response; the first produced file is used when {@code null}
   * @param userId the acting user name (used only to shape the content URL)
   * @return the produced document bytes (never {@code null})
   * @throws IllegalStateException on any Document Server failure, with an
   *           LLM-directed message
   */
  byte[] runDocBuilderScript(String scriptBody,
                             Map<String, byte[]> assets,
                             String outputFormat,
                             String outputName,
                             String userId);

  /**
   * Writes new content onto an existing document node (as the current user) and
   * creates a new version, so a Document Builder MODIFY result is saved as a new
   * version of the source file.
   *
   * @param node the existing document node (resolved in the user's session)
   * @param content the new file bytes
   * @param userId the acting user name, stored as last modifier
   * @throws RepositoryException on a storage error
   */
  void saveNewVersion(Node node, byte[] content, String userId) throws RepositoryException;

  /**
   * Tells whether the user may be shown the location of the document: the
   * document is in the user's own personal drive, in a space the user is a
   * member of, or in the drive of a group the user is a member of. A read right
   * on the document itself (a direct share, a public document) does not give
   * its location.
   *
   * @param node the document node
   * @param userId the user name, null for a visitor without an account
   * @return true when the user can be given the location of the document
   * @throws RepositoryException when the path of the document cannot be read
   */
  boolean canAccessDocumentLocation(Node node, String userId) throws RepositoryException;

  /**
   * Closes the editor configs a document conversion (a thumbnail, an export)
   * left active and that no editor ever opened, so that no co-editor joins
   * their keys. They stay resolvable by key until the closed configs retention
   * purges them. It clears the calling thread's JPA persistence context: call it
   * outside any scope that holds managed entities.
   *
   * @return the number of closed configs
   */
  int closeUnopenedConversionConfigs();

  /**
   * Closes the active editor configs of a document whose content was written
   * outside the editor session that holds them (an upload of a new version from
   * Documents, another editor session's save), so that the next opening gets a new
   * document key and the Document Server fetches the written content instead of
   * serving the content it holds for the old key. The configs are closed, never
   * deleted: the sessions still open keep their callbacks resolvable until the
   * closed configs retention purges them, and their editors are told the
   * content changed. A write by an editor session closes nothing of its own
   * key: {@link DocumentStatus#getKey()} of the notification is that key, null
   * for a write outside any editor.
   *
   * @param docId the document node's UUID
   * @param userId the user who wrote the content, may be null
   */
  void contentUpdatedOutsideEditor(String docId, String userId);
}
