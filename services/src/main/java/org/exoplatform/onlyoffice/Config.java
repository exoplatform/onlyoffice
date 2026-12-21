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

import java.io.Externalizable;
import java.io.IOException;
import java.io.ObjectInput;
import java.io.ObjectOutput;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Calendar;

import javax.crypto.SecretKey;

import org.exoplatform.onlyoffice.Config.Document.Info;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.ws.frameworks.json.impl.JsonException;
import org.exoplatform.ws.frameworks.json.impl.JsonGeneratorImpl;

import io.jsonwebtoken.Jwts;

/**
 * Onlyoffice editor config for its JS API. <br>
 * This class implements {@link Externalizable} for serialization in eXo cache
 * (actual in cluster). Created by The eXo Platform SAS.
 * 
 * @author <a href="mailto:pnedonosko@exoplatform.com">Peter Nedonosko</a>
 * @version $Id: Editor.java 00000 Feb 12, 2016 pnedonosko $
 */
public class Config implements Externalizable {

  /** The Constant LOG. */
  private static final Log                LOG             = ExoLogger.getLogger(Config.class);

  /** The Constant DATETIME_FORMAT. */
  protected static final SimpleDateFormat DATETIME_FORMAT = new SimpleDateFormat("MM/dd/yyyy");

  /** The Constant NO_LANG. */
  protected static final String           NO_LANG         = "no_lang".intern();

  /** The Constant EMPTY. */
  protected static final String           EMPTY           = "".intern();

  /** The subject of the token that signs a configuration. */
  private static final String             JWT_SUBJECT              = "exo-onlyoffice";

  /** The claim of the token that holds the document. */
  private static final String             JWT_CLAIM_DOCUMENT       = "document";

  /** The claim of the token that holds the editor configuration. */
  private static final String             JWT_CLAIM_EDITOR_CONFIG  = "editorConfig";

  /** The claim of the token that holds the document type. */
  private static final String             JWT_CLAIM_DOCUMENT_TYPE  = "documentType";

  protected Long databaseId;

  public Long getDatabaseId() {
    return databaseId;
  }

  public void setDatabaseId(Long databaseId) {
    this.databaseId = databaseId;
  }

  /**
   * The Class Builder.
   */
  public static class Builder {

    /** The document ID in storage. */
    protected final String docId;

    /** The workspace of the storage. */
    protected final String workspace;

    /** The path. */
    protected final String path;

    /** The document type. */
    protected final String documentType;

    /** The documentserver url. */
    // DocumentServer link
    protected final String documentserverUrl;

    /** The platform REST URL base. */
    // if set will be used to generate file and callback URLs, for this config
    // and its copies for other users.
    protected String       platformRestUrl;

    /** The editor page at platform URL. */
    protected String       editorUrl;

    /** The document server secret key. **/
    protected String       documentserverSecret;

    /** The last modifier. **/
    protected String       lastModifier;

    /** The lastModified. **/
    protected String       lastModified;

    /** The display path. */
    protected String       displayPath;

    /** The download url for viewer mode. */
    protected String       downloadUrl;

    /** The comment.  */
    protected String       comment;

    /** The drive.  */
    protected String       drive;

    /** The rename allowed indicator. */
    protected Boolean      renameAllowed;

    /**  The indicator to show if the document has a file activity. */
    protected Boolean      isActivity;

    /** The ECMS explorer page URL. */
    protected URI          explorerUri;

    /** The document. */
    // Document
    protected String       fileType, key, title, url;

    /** The folder. */
    // Document.Info
    protected String       owner, uploaded, folder;

    /** The editor. */
    // Editor
    protected String       callbackUrl, lang, mode;

    /** The user. */
    // Editor.User
    protected String       userId, name;
    
    protected boolean      canAccessDocumentLocation;

    protected boolean      sharedWithUser;

    protected boolean      fromRecycleBin;

    protected boolean      allowEdition = true;

    protected boolean      restrictedDownload;

    protected boolean      keptInside;

    /**
     * Instantiates a new builder.
     *
     * @param documentserverUrl the document server URL
     * @param documentType the document type
     * @param workspace the workspace
     * @param path the path
     * @param docId the doc id
     */
    protected Builder(String documentserverUrl, String documentType, String workspace, String path, String docId) {
      this.documentserverUrl = documentserverUrl;
      this.documentType = documentType;
      this.docId = docId;
      this.workspace = workspace;
      this.path = path;
    }

    /**
     * Generate file and callback URLs using given Platform base URL. This will
     * erase these URLs explicitly set previously.
     *
     * @param platformRestUrl the platform URL
     * @return the builder
     */
    public Builder generateUrls(String platformRestUrl) {
      this.platformRestUrl = platformRestUrl;
      return this;
    }

    /**
     * Editor page URL.
     *
     * @param editorUrl the editor url
     * @return the builder
     */
    public Builder editorUrl(String editorUrl) {
      this.editorUrl = editorUrl;
      return this;
    }

    /**
     * URI of ECMS explorer page with a document.
     *
     * @param uri the URI of the page
     * @return the builder
     */
    public Builder explorerUri(URI uri) {
      this.explorerUri = uri;
      return this;
    }

    public Builder explorerUri(String url) {
      if (url == null) {
        this.explorerUri = null;
        return this;
      }
      try {
        this.explorerUri(new URI(url));
      } catch (URISyntaxException e) {
        LOG.error("Unable to create URI from url {}", url);
        this.explorerUri=null;
      }
      return this;
    }

    /**
     * Title.
     *
     * @param title the title
     * @return the builder
     */
    public Builder title(String title) {
      this.title = title;
      return this;
    }

    /**
     * Key.
     *
     * @param key the key
     * @return the builder
     */
    public Builder key(String key) {
      this.key = key;
      return this;
    }

    /**
     * File type.
     *
     * @param fileType the file type
     * @return the builder
     */
    public Builder fileType(String fileType) {
      this.fileType = fileType;
      return this;
    }

    /**
     * Url.
     *
     * @param url the url
     * @return the builder
     */
    public Builder url(String url) {
      this.url = url;
      return this;
    }

    /**
     * Owner.
     *
     * @param owner the owner
     * @return the builder
     */
    public Builder owner(String owner) {
      this.owner = owner;
      return this;
    }

    /**
     * Uploaded.
     *
     * @param uploadedTime the created time
     * @return the builder
     */
    public Builder uploaded(Calendar uploadedTime) {
      this.uploaded = DATETIME_FORMAT.format(uploadedTime.getTime());
      return this;
    }

    public Builder uploaded(String date) {
      this.uploaded = date;
      return this;
    }
    /**
     * Display path.
     *
     * @param displayPath the created displayPath
     * @return the builder
     */
    public Builder displayPath(String displayPath) {
      this.displayPath = displayPath;
      return this;
    }

    /**
     * Comment.
     *
     * @param comment the created comment
     * @return the builder
     */
    public Builder comment(String comment) {
      this.comment = comment;
      return this;
    }

    /**
     * Drive.
     *
     * @param drive the created drive
     * @return the builder
     */
    public Builder drive(String drive) {
      this.drive = drive;
      return this;
    }

    /**
     * Rename allowed.
     *
     * @param renameAllowed the renameAllowed
     * @return the builder
     */
    public Builder renameAllowed(Boolean renameAllowed) {
      this.renameAllowed = renameAllowed;
      return this;
    }

    /**
     * IsActivity.
     * 
     * @param isActivity the has isActivity
     * @return the builder
     */
    public Builder isActivity(Boolean isActivity) {
      this.isActivity = isActivity;
      return this;
    }

    /**
     * Folder.
     *
     * @param folder the folder
     * @return the builder
     */
    public Builder folder(String folder) {
      this.folder = folder;
      return this;
    }

    /**
     * Callback url.
     *
     * @param callbackUrl the callback url
     * @return the builder
     */
    public Builder callbackUrl(String callbackUrl) {
      this.callbackUrl = callbackUrl;
      return this;
    }

    /**
     * Lang.
     *
     * @param lang the lang
     * @return the builder
     */
    public Builder lang(String lang) {
      this.lang = lang;
      return this;
    }

    /**
     * Mode.
     *
     * @param mode the mode
     * @return the builder
     */
    public Builder mode(String mode) {
      this.mode = mode;
      return this;
    }

    /**
     * User id.
     *
     * @param userId the user id
     * @return the builder
     */
    public Builder userId(String userId) {
      this.userId = userId;
      return this;
    }

    /**
     * User name.
     *
     * @param name the name
     * @return the builder
     */
    public Builder userName(String name) {
      this.name = name;
      return this;
    }

    /**
     * Secret.
     *
     * @param documentServerSecret the document server secret
     * @return the builder
     */
    public Builder secret(String documentServerSecret) {
      this.documentserverSecret = documentServerSecret;
      return this;
    }

    /**
     * Sets last modifier.
     *
     * @param lastModifier the last Modifier
     * @return the builder
     */
    public Builder lastModifier(String lastModifier) {
      this.lastModifier = lastModifier;
      return this;
    }

    /**
     * Sets last modified.
     *
     * @param lastModified the last modified
     * @return the builder
     */
    public Builder lastModified(String lastModified) {
      this.lastModified = lastModified;
      return this;
    }

    /**
     * Sets can access document path or not.
     *
     * @param canAccess the access document path
     * @return the builder
     */
    public Builder canAccessDocumentLocation(boolean canAccess) {
      this.canAccessDocumentLocation = canAccess;
      return this;
    }

    /**
     * Sets whether the document is shared with the user by name, so that the
     * editor's back button takes a user who cannot browse its folder to their
     * Shared folder.
     *
     * @param shared true when the document is shared with the user
     * @return the builder
     */
    public Builder sharedWithUser(boolean shared) {
      this.sharedWithUser = shared;
      return this;
    }

    /**
     * Sets whether the document is viewed from a Recycle Bin, which stays open
     * where the viewer was opened from: the viewer offers no way back.
     *
     * @param fromRecycleBin true when the document is viewed from a Recycle Bin
     * @return the builder
     */
    public Builder fromRecycleBin(boolean fromRecycleBin) {
      this.fromRecycleBin = fromRecycleBin;
      return this;
    }

    /**
     * Download url.
     *
     * @param downloadUrl the download url
     * @return the builder
     */
    public Builder downloadUrl(String downloadUrl) {
      this.downloadUrl = downloadUrl;
      return this;
    }
  
    /**
     * Allow edition
     *
     * @param allowEdition the allowEdition
     * @return the builder
     */
    public Builder setAllowEdition(boolean allowEdition) {
      this.allowEdition = allowEdition;
      return this;
    }

    public Builder setRestrictedDownload(boolean restrictedDownload) {
      this.restrictedDownload = restrictedDownload;
      return this;
    }

    /**
     * Sets whether the document lies in a space keeping its documents inside:
     * it is then neither downloaded nor printed from the editor or the viewer
     * (EXO-93225).
     *
     * @param keptInside true when the document's space keeps its documents
     *          inside
     * @return the builder
     */
    public Builder keptInside(boolean keptInside) {
      this.keptInside = keptInside;
      return this;
    }

    /**
     * Builds the.
     *
     * @return the config
     */
    public Config build() {
      if (platformRestUrl != null) {
        this.url = contentUrl(platformRestUrl, userId, key);
        this.callbackUrl = new StringBuilder(platformRestUrl).append("/onlyoffice/editor/status/")
                                                             .append(userId)
                                                             .append("/")
                                                             .append(key)
                                                             .toString();
      }

      Document.Info info = new Document.Info(owner, uploaded, folder);
      Document.Permissions permissions = Document.Permissions.of(OnlyofficeEditorService.FILLFORM_MODE.equals(this.mode),
                                                                 this.allowEdition,
                                                                 this.restrictedDownload,
                                                                 this.keptInside);
      Document document = new Document(key, fileType, title, url, info, permissions);
      Editor.User user = new Editor.User(userId, name);
      Editor editor = new Editor(callbackUrl, lang, mode, user);
      editor.setCanAccessDocumentLocation(this.canAccessDocumentLocation);
      editor.setFromRecycleBin(this.fromRecycleBin);
      EditorPage editorPage = new EditorPage(comment, renameAllowed, displayPath, lastModifier, lastModified,drive);
      Config config = new Config(documentserverUrl,
                                 platformRestUrl,
                                 editorUrl,
                                 explorerUri,
                                 documentType,
                                 workspace,
                                 path,
                                 downloadUrl,
                                 editorPage,
                                 isActivity,
                                 docId,
                                 document,
                                 editor);
      config.sharedWithUser = this.sharedWithUser;
      SecretKey signingKey = DocumentServerTokens.signingKey(documentserverSecret);
      if (signingKey != null) {
        String jwtToken = sign(signingKey, document, editor, documentType);
        config.setToken(jwtToken);
      }

      return config;
    }

  }

  /**
   * The Onlyoffice Document.
   */
  public static class Document {

    /**
     * The Class Info.
     */
    public static class Info {

      /** The owner. */
      protected final String owner;

      /** The uploaded. */
      protected final String uploaded; // '2010-07-07 3:46 PM'

      /** The folder. */
      protected final String folder;   // 'Example Files'

      /**
       * Instantiates a new info.
       *
       * @param owner the owner
       * @param uploaded the uploaded
       * @param folder the folder
       */
      protected Info(String owner, String uploaded, String folder) {
        super();
        this.owner = owner;
        this.uploaded = uploaded;
        this.folder = folder;
      }

      /**
       * Gets the owner.
       *
       * @return the owner
       */
      public String getOwner() {
        return owner;
      }

      /**
       * Gets the uploaded.
       *
       * @return the uploaded
       */
      public String getUploaded() {
        return uploaded;
      }

      /**
       * Gets the folder.
       *
       * @return the folder
       */
      public String getFolder() {
        return folder;
      }

    }

    /**
     * The Class Permissions.
     */
    public static abstract class Permissions {

      /** The download. */
      protected final boolean download;

      /** The edit. */
      protected final boolean edit;
  
      /** The print. */
      protected final boolean print;

      protected final boolean fillForms;

      /**
       * Instantiates a new permissions.
       *
       * @param download the download
       * @param edit the edit
       * @param print the print
       */
  
      protected Permissions(boolean download, boolean edit, boolean print, boolean fillForms) {
        this.download = download;
        this.edit = edit;
        this.print=print;
        this.fillForms=fillForms;
      }

      /**
       * Checks if is download.
       *
       * @return the download
       */
      public boolean isDownload() {
        return download;
      }

      /**
       * Checks if is edits the.
       *
       * @return the edit
       */
      public boolean isEdit() {
        return edit;
      }
      /**
       * Checks if is print the.
       *
       * @return the print
       */
      public boolean isPrint() {
        return print;
      }

      public boolean isFillForms() {
        return fillForms;
      }

      /**
       * Decides the permissions a document is opened with, each time it is
       * opened. A document neither edited nor filled is only read: no
       * download, no print. In a space keeping its documents inside, it is
       * neither downloaded nor printed, and is edited or filled as it would be
       * otherwise. Else, while the administrator suspends the download, it is
       * edited without being downloaded; otherwise it is filled, or edited,
       * downloaded and printed.
       *
       * @param fillForms true when the document is opened to fill its forms
       * @param edit true when the document may be edited
       * @param restrictedDownload true while the administrator suspends the
       *          download of documents
       * @param keptInside true when the document's space keeps its documents
       *          inside
       * @return the permissions to open the document with
       */
      public static Permissions of(boolean fillForms, boolean edit, boolean restrictedDownload, boolean keptInside) {
        if (!fillForms && !edit) {
          return new NoPermissions();
        } else if (keptInside) {
          return fillForms ? new KeptInsideFillFormPermissions() : new KeptInsidePermissions();
        } else if (restrictedDownload) {
          return new EditRestrictedPermissions();
        } else {
          return fillForms ? new FillFormPermissions() : new EditPermissions();
        }
      }

    }

    /**
     * The Class EditPermissions.
     */
    public static class EditPermissions extends Permissions {

      /**
       * Instantiates a new edits the permissions.
       */
      protected EditPermissions() {
        super(true, true,true,false);
      }
    }
  
    public static class NoPermissions extends Permissions {
    
      /**
       * Instantiates a new views the permissions.
       */
      protected NoPermissions() {
        super(false, false,false,false );
      }
    }

    public static class FillFormPermissions extends Permissions {

      /**
       * Instantiates a new views the permissions.
       */
      protected FillFormPermissions() {
        super(true, false,false,true );
      }
    }

    public static class EditRestrictedPermissions extends Permissions {

      protected EditRestrictedPermissions() {
        super(false, true, true, false);
      }
    }

    /** The file type. */
    protected final String      fileType;

    /** The key. */
    protected final String      key;

    /** The title. */
    protected final String      title;

    /** The url. */
    protected final String      url;

    /** The info. */
    protected final Info        info;

    /** The permissions. */
    protected final Permissions permissions;

    /**
     * Instantiates a new document.
     *
     * @param key the key
     * @param fileType the file type
     * @param title the title
     * @param url the url
     * @param info the info
     * @param permissions the permissions
     */
    protected Document(String key, String fileType, String title, String url, Info info, Permissions permissions) {
      super();
      this.fileType = fileType;
      this.key = key;
      this.title = title;
      this.url = url;
      this.info = info;
      this.permissions = permissions;
    }

    /**
     * For user.
     *
     * @param id the id
     * @param name the name
     * @param url the url
     * @return the document
     */
    protected Document forUser(String id, String name, String url) {
      return new Document(key, fileType, title, url, info, permissions);
    }

    /**
     * Gets the file type.
     *
     * @return the fileType
     */
    public String getFileType() {
      return fileType;
    }

    /**
     * Gets the key.
     *
     * @return the key
     */
    public String getKey() {
      return key;
    }

    /**
     * Gets the title.
     *
     * @return the title
     */
    public String getTitle() {
      return title;
    }

    /**
     * Gets the url.
     *
     * @return the url
     */
    public String getUrl() {
      return url;
    }

    /**
     * Gets the info.
     *
     * @return the info
     */
    public Info getInfo() {
      return info;
    }

    /**
     * Gets the permissions.
     *
     * @return the permissions
     */
    public Permissions getPermissions() {
      return permissions;
    }

    /**
     * Creates a copy of this document with different permissions.
     *
     * @param newPermissions the new permissions
     * @return a new Document with the given permissions
     */
    public Document withPermissions(Permissions newPermissions) {
      return new Document(key, fileType, title, url, info, newPermissions);
    }

    /**
     * Gives a copy of this document whose info does not name the parent
     * folder. A document with no folder in its info is returned as is.
     *
     * @return a document that does not reveal the parent folder
     */
    protected Document withoutFolder() {
      if (info == null || info.folder == null) {
        return this;
      }
      return new Document(key,
                          fileType,
                          title,
                          url,
                          new Info(info.owner, info.uploaded, OnlyofficeEditorServiceImpl.HIDDEN_FOLDER),
                          permissions);
    }
  }

  /**
   * The Onlyoffice Editor.
   */
  public static class Editor {

    /**
     * The Class User.
     */
    public static class User {

      /** The id. */
      protected final String id;

      /** The name. */
      protected final String name;

      /** The lastModified timestamp. */
      protected Long         lastModified = Long.valueOf(0);

      /** The last saved timestamp. */
      protected Long         lastSaved    = Long.valueOf(0);

      /** The last link saved timestamp. */
      protected Long         linkSaved    = Long.valueOf(0);

      /** The download link. */
      protected String       downloadLink;

      /**
       * Instantiates a new user.
       *
       * @param id the id
       * @param name the name
       */
      protected User(String id, String name) {
        super();
        this.id = id;
        this.name = name;
      }

      /**
       * Gets the id.
       *
       * @return the id
       */
      public String getId() {
        return id;
      }

      /**
       * Gets the name.
       *
       * @return the name
       */
      public String getName() {
        return name;
      }

      /**
       * Gets the lastModified.
       * 
       * @return the lastModified
       */
      public long getLastModified() {
        return lastModified;
      }

      /**
       * Sets the lastModified.
       * 
       * @param lastModified the lastModified
       */
      public void setLastModified(long lastModified) {
        this.lastModified = lastModified;
      }

      /**
       * Gets the linkSaved.
       * 
       * @return the linkSaved
       */
      public long getLinkSaved() {
        return linkSaved;
      }

      /**
       * Sets the linkSaved.
       * 
       * @param linkSaved the linkSaved
       */
      public void setLinkSaved(long linkSaved) {
        this.linkSaved = linkSaved;
      }

      /**
       * Gets the downloadLink.
       * 
       * @return the downloadLink
        */
      public String getDownloadLink() {
        return downloadLink;
      }

      /**
       * Sets the downloadLink.
       * 
       * @param downloadLink the downloadLink
       */
      public void setDownloadLink(String downloadLink) {
        this.downloadLink = downloadLink;
      }

      /**
       * Gets the last saved.
       *
       * @return the lastSaved
       */
      public long getLastSaved() {
        return lastSaved;
      }

      /**
       * Sets the last saved.
       *
       * @param lastSaved the lastSaved to set
       */
      public void setLastSaved(long lastSaved) {
        this.lastSaved = lastSaved;
      }
    }

    /** The callback url. */
    protected final String callbackUrl;

    /** The user. */
    protected final User   user;

    /** The lang. */
    protected String       lang;

    /** The mode. */
    protected String       mode;

    protected boolean      canAccessDocumentLocation;

    protected boolean      fromRecycleBin;

    /**
     * Instantiates a new editor.
     *
     * @param callbackUrl the callback url
     * @param lang the lang
     * @param mode the mode
     * @param user the user
     */
    protected Editor(String callbackUrl, String lang, String mode, User user) {
      super();
      this.callbackUrl = callbackUrl;
      this.lang = lang;
      this.mode = mode != null && mode.equals("fillform") ? "edit" : mode;
      this.user = user;
    }

    /**
     * Sets if can access to document path.
     *
     * @param canAccess the can access variable
     */
    public void setCanAccessDocumentLocation(boolean canAccess) {
      this.canAccessDocumentLocation = canAccess;
    }


    /**
     * Is canAccessDocumentLocation.
     *
     * @return the isCanAccessDocumentLocation
     */
    public Boolean isCanAccessDocumentLocation() {
      return canAccessDocumentLocation;
    }

    /**
     * Sets whether the document is viewed from a Recycle Bin.
     *
     * @param fromRecycleBin true when the document is viewed from a Recycle Bin
     */
    public void setFromRecycleBin(boolean fromRecycleBin) {
      this.fromRecycleBin = fromRecycleBin;
    }

    /**
     * Tells whether the document is viewed from a Recycle Bin, whose viewer
     * offers no way back.
     *
     * @return true when the document is viewed from a Recycle Bin
     */
    public Boolean isFromRecycleBin() {
      return fromRecycleBin;
    }

    /**
     * Gets the callback url.
     *
     * @return the callbackUrl
     */
    public String getCallbackUrl() {
      return callbackUrl;
    }

    /**
     * Gets the language of user editor.
     *
     * @return the lang can be <code>null</code> if unable to define from user
     *         profile
     */
    public String getLang() {
      return lang;
    }

    /**
     * Sets the lang.
     *
     * @param lang the lang to set
     */
    public void setLang(String lang) {
      this.lang = lang;
    }

    /**
     * Gets the mode.
     *
     * @return the mode
     */
    public String getMode() {
      return mode;
    }

    /**
     * Sets the mode.
     *
     * @param mode the new mode
     */
    public void setMode(String mode) {
      this.mode = mode;
    }

    /**
     * Gets the user.
     *
     * @return the user
     */
    public User getUser() {
      return user;
    }

    /**
     * Gives this editor configuration as a browser may receive it: its user
     * carries no link to the document's file that the Document Server gave
     * for a save, which only the server's save paths read.
     *
     * @return this editor configuration when its user holds no such link, a
     *         copy without it otherwise
     */
    protected Editor forBrowser() {
      if (user == null || user.downloadLink == null) {
        return this;
      }
      User browserUser = new User(user.id, user.name);
      browserUser.lastModified = user.lastModified;
      browserUser.lastSaved = user.lastSaved;
      browserUser.linkSaved = user.linkSaved;
      Editor browserEditor = new Editor(callbackUrl, lang, mode, browserUser);
      browserEditor.canAccessDocumentLocation = canAccessDocumentLocation;
      browserEditor.fromRecycleBin = fromRecycleBin;
      return browserEditor;
    }

    /**
     * For user.
     *
     * @param id the id
     * @param name the name
     * @param lang the lang
     * @param callbackUrl the callback url
     * @return the editor
     */
    protected Editor forUser(String id, String name, String lang, String callbackUrl) {
      User otherUser = new User(id, name);
      // FYI locks maintenance will introduce complex logic
      // simpler: each user may contain own lock token only, but don't rely on
      // others
      // otherUser.setLockToken(user.getLockToken());
      return new Editor(callbackUrl, lang, mode, otherUser);
    }
  }

  /**
   * Editor.
   *
   * @param documentserverUrl the documentserver url
   * @param documentType the document type
   * @param workspace the workspace
   * @param path the path
   * @param docId the document ID
   * @return the builder
   */
  public static Builder editor(String documentserverUrl, String documentType, String workspace, String path, String docId) {
    return new Builder(documentserverUrl, documentType, workspace, path, docId);
  }

  /**
   * File url.
   *
   * @param baseUrl the platform url
   * @param userId the user id
   * @param key the key
   * @return the string
   */
  protected static String fileUrl(CharSequence baseUrl, String userId, String key) {
    return contentUrl(baseUrl, userId, key);
  }

  /**
   * The URL the Document Server fetches a document's content at, the one shape
   * of every content URL the addon builds: the content endpoint's path, then
   * the user as a percent-encoded path segment, then the key.
   *
   * @param baseUrl the REST URL of the platform, without a trailing slash
   * @param userId the user the content is served to, {@code "null"} when it is
   *          null
   * @param key the document key
   * @return the content URL
   */
  public static String contentUrl(CharSequence baseUrl, String userId, String key) {
    return new StringBuilder(baseUrl).append("/onlyoffice/editor/content/")
                                     .append(URLEncoder.encode(String.valueOf(userId), StandardCharsets.UTF_8).replace("+", "%20"))
                                     .append("/")
                                     .append(key)
                                     .toString();
  }

  /**
   * Callback url.
   *
   * @param baseUrl the platform url
   * @param userId the user id
   * @param key the key
   * @return the string
   */
  protected static String callbackUrl(CharSequence baseUrl, String userId, String key) {
    return new StringBuilder(baseUrl).append("/onlyoffice/editor/status/").append(userId).append("/").append(key).toString();
  }

  /** The Document Server URL. */
  private String                          documentserverUrl, documentserverJsUrl;

  public String getPlatformRestUrl() {
    return platformRestUrl;
  }

  /** The Platform REST URL base (to generate file URLs for users). */
  private String                          platformRestUrl;

  /** The editor page URL. */
  private String                          editorUrl;

  /** The explorer page URL (ECMS Explorer page). */
  private transient URI                   explorerUri;

  /** The workspace. */
  private String                          workspace;

  /** The path. */
  private String                          path;

  /** The download url. */
  private String                          downloadUrl;

  /** The editor page. */
  private EditorPage                      editorPage       = new EditorPage();

  /**  The isActivity. */
  private Boolean                         isActivity;

  /** The document ID in storage. */
  private String                          docId;

  /** The document type. */
  private String                          documentType;

  /** The token. */
  private String                          token;

  /** The document. */
  private Document                        document;

  /** The editor config. */
  private Editor                          editorConfig;

  /** The error. */
  private String                          error;

  /** The same modifier. */
  private transient ThreadLocal<Boolean>  sameModifier     = new ThreadLocal<>();

  /** The previous modified. */
  private transient ThreadLocal<Calendar> previousModified = new ThreadLocal<>();

  /**
   * Marker of editor state. By default editor state is undefined and will be
   * treated as not open nor not closed. When editor will be open in Onlyoffice
   * it will send a status (1) and then need mark the editor open.
   */
  private Boolean                         open;

  /**
   * Marker for transient state between an UI closed in eXo and actually saved
   * data submitted from Onlyoffice DS.
   */
  private Boolean                         closing;

  /**  The open timestamp. */
  private Long                            openedTime;

  /**  The close timestamp. */
  private Long                            closedTime;

  /**  The back to path. */
  private String backTo;

  /**
   * Whether the document is shared by name with the user this configuration
   * was made for.
   */
  private boolean sharedWithUser;

  /**
   * Instantiates a new config for use with {@link Externalizable} methods. User
   * by serialization.
   */
  public Config() {
    // nothing
  }

  /**
   * Editor config constructor.
   *
   * @param documentserverUrl the documentserver URL
   * @param platformRestUrl the platform url
   * @param editorUrl the editor url
   * @param explorerUri the explorer uri
   * @param documentType the document type
   * @param workspace the workspace
   * @param path the path
   * @param downloadUrl the download url
   * @param editorPage the editor page
   * @param isActivity the isActivity
   * @param docId the document ID
   * @param document the document
   * @param editor the editor
   */
  protected Config(String documentserverUrl,
                   String platformRestUrl,
                   String editorUrl,
                   URI explorerUri,
                   String documentType,
                   String workspace,
                   String path,
                   String downloadUrl,
                   EditorPage editorPage,
                   Boolean isActivity,
                   String docId,
                   Document document,
                   Editor editor) {
    this.workspace = workspace;
    this.path = path;
    this.downloadUrl = downloadUrl;
    this.isActivity = isActivity;
    this.editorPage = editorPage;
    this.docId = docId;
    this.documentType = documentType;
    this.documentserverUrl = documentserverUrl;
    this.documentserverJsUrl = new StringBuilder(documentserverUrl).append("apps/api/documents/api.js").toString();
    this.platformRestUrl = platformRestUrl;
    this.editorUrl = editorUrl;
    this.explorerUri = explorerUri;
    this.document = document;
    this.editorConfig = editor;
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public void writeExternal(ObjectOutput out) throws IOException {
    // Strings
    writeUTF(out, workspace);
    writeUTF(out, path);
    writeUTF(out, docId);
    writeUTF(out, token);
    writeUTF(out, downloadUrl);
    writeUTF(out, documentType);
    writeUTF(out, documentserverUrl);
    writeUTF(out, documentserverJsUrl);
    out.writeUTF(platformRestUrl == null ? EMPTY : platformRestUrl.toString());
    writeUTF(out, editorUrl);
    writeBoolean(out, isActivity);
    out.writeObject(explorerUri);

    out.writeUTF(open != null ? open.toString() : EMPTY);
    // Note: closing state isn't replicable
    out.writeUTF(error != null ? error : EMPTY);

    // Objects
    // EditorPage: displayPath, comment, renameAllowed, lastModifier, lastModified, drive.
    writeUTF(out, editorPage.displayPath);
    writeUTF(out, editorPage.comment);
    writeBoolean(out, editorPage.renameAllowed);
    writeUTF(out, editorPage.lastModifier);
    writeUTF(out, editorPage.lastModified);
    writeUTF(out, editorPage.drive);

    // Document: key, fileType, title, url, info(owner, uploaded, folder), permissions type
    writeUTF(out, document.getKey());
    writeUTF(out, document.getFileType());
    writeUTF(out, document.getTitle());
    writeUTF(out, document.getUrl());
    Info documentInfo = document.getInfo();
    writeUTF(out, documentInfo.getOwner());
    writeUTF(out, documentInfo.getUploaded());
    writeUTF(out, documentInfo.getFolder());
    writeUTF(out, document.getPermissions().getClass().getName());

    // Editor: callbackUrl, lang, mode, user(userId, name)
    writeUTF(out, editorConfig.getCallbackUrl());
    String elang = editorConfig.getLang();
    writeUTF(out, elang != null ? elang : NO_LANG);
    writeUTF(out, editorConfig.getMode());
    writeUTF(out, editorConfig.getUser().getId());
    writeUTF(out, editorConfig.getUser().getName());
    out.writeLong(editorConfig.getUser().getLastModified());
    out.writeLong(editorConfig.getUser().getLastSaved());
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public void readExternal(ObjectInput in) throws IOException, ClassNotFoundException {
    // Strings
    this.workspace = in.readUTF();
    this.path = in.readUTF();
    this.docId = in.readUTF();
    this.token = in.readUTF();
    this.downloadUrl = in.readUTF();
    this.documentType = in.readUTF();
    this.documentserverUrl = in.readUTF();
    this.documentserverJsUrl = in.readUTF();
    this.platformRestUrl = in.readUTF();
    this.editorUrl = in.readUTF();
    this.isActivity = in.readBoolean();
    try {
      this.explorerUri = (URI) in.readObject();
    } catch (Exception e) {
      LOG.warn("Error deserializing explorer URI for " + path, e);
      this.explorerUri = null;
    }
    String openString = in.readUTF();
    // Note: closing state isn't replicable (due to short lifecycle, few seconds
    // max and it's valuable
    // per-user session only, but in cluster with sticky sessions an user will
    // not call another server).
    if (EMPTY.equals(openString)) {
      open = closing = null;
    } else {
      open = Boolean.valueOf(openString);
      closing = new Boolean(false);
    }
    String errorString = in.readUTF();
    if (EMPTY.equals(errorString)) {
      error = null;
    } else {
      error = errorString;
    }

    // Objects
    // EditorPage: displayPath, comment, renameAllowed, lastModifier, lastModified, drive.
    String edisplayPath = in.readUTF();
    String ecomment = in.readUTF();
    Boolean erenameAllowed = in.readBoolean();
    String emodifier = in.readUTF();
    String emodified = in.readUTF();
    String edrive = in.readUTF();
    this.editorPage = new EditorPage(ecomment, erenameAllowed, edisplayPath, emodifier, emodified,edrive);

    // Document: key, fileType, title, url, info(owner, uploaded, folder), permissions type
    String dkey = in.readUTF();
    String dfileType = in.readUTF();
    String dtitle = in.readUTF();
    String durl = in.readUTF();
    String diauthor = in.readUTF();
    String dicreated = in.readUTF();
    String difolder = in.readUTF();
    Document.Info dinfo = new Document.Info(diauthor, dicreated, difolder);
    String permissionsType = in.readUTF();
    Document.Permissions permissions;
    if (Document.EditRestrictedPermissions.class.getName().equals(permissionsType)) {
      permissions = new Document.EditRestrictedPermissions();
    } else if (KeptInsidePermissions.class.getName().equals(permissionsType)) {
      permissions = new KeptInsidePermissions();
    } else if (KeptInsideFillFormPermissions.class.getName().equals(permissionsType)) {
      permissions = new KeptInsideFillFormPermissions();
    } else if (Document.FillFormPermissions.class.getName().equals(permissionsType)) {
      permissions = new Document.FillFormPermissions();
    } else if (Document.NoPermissions.class.getName().equals(permissionsType)) {
      permissions = new Document.NoPermissions();
    } else {
      permissions = new Document.EditPermissions();
    }
    this.document = new Document(dkey, dfileType, dtitle, durl, dinfo, permissions);

    // Editor: callbackUrl, lang, mode, user(userId, name)
    String ecallbackUrl = in.readUTF();
    String elang = in.readUTF();
    if (NO_LANG.equals(elang)) {
      elang = null;
    }
    String emode = in.readUTF();
    String euid = in.readUTF();
    String euname = in.readUTF();
    long lastModified = in.readLong();
    long lastSaved = in.readLong();
    Editor.User euser = new Editor.User(euid, euname);
    euser.setLastModified(lastModified);
    euser.setLastSaved(lastSaved);
    this.editorConfig = new Editor(ecallbackUrl, elang, emode, euser);
  }

  /**
   * Gets the documentserver js url.
   *
   * @return the documentserverJsUrl
   */
  public String getDocumentserverJsUrl() {
    return documentserverJsUrl;
  }

  /**
   * Gets the documentserver url.
   *
   * @return the documentserverUrl
   */
  public String getDocumentserverUrl() {
    return documentserverUrl;
  }

  /**
   * Gets the token.
   *
   * @return the token
   */
  public String getToken() {
    return token;
  }

  /**
   * Sets the token.
   *
   * @param token the token
   */
  public void setToken(String token) {
    this.token = token;
  }

  /**
   * Gives the document of this configuration the permissions decided for an
   * opening, and signs the token again over the changed document, so that the
   * token and the configuration give the same permissions. With no usable
   * secret, no token was signed and none is.
   *
   * @param permissions the permissions decided for the opening
   * @param documentserverSecret the document server secret
   */
  public void setPermissions(Document.Permissions permissions, String documentserverSecret) {
    this.document = document.withPermissions(permissions);
    SecretKey signingKey = DocumentServerTokens.signingKey(documentserverSecret);
    if (signingKey != null) {
      this.token = sign(signingKey, document, editorConfig, documentType);
    }
  }

  /**
   * Gets a workspace of the storage.
   *
   * @return the workspace
   */
  public String getWorkspace() {
    return workspace;
  }

  /**
   * Gets the path in storage.
   *
   * @return the path
   */
  public String getPath() {
    return path;
  }

  /**
   * Is activity.
   *
   * @return the isActivity
   */
  public Boolean isActivity() {
    return isActivity;
  }

  /**
   * Gets the editor page.
   *
   * @return the editorPage
   */
  public EditorPage getEditorPage() {
    return editorPage;
  }

  /**
   * Gets the document ID in storage.
   *
   * @return the docId
   */
  public String getDocId() {
    return docId;
  }

  /**
   * Gets the editor absolute URL.
   *
   * @return the editorUrl
   */
  public String getEditorUrl() {
    return editorUrl;
  }

  /**
   * Gets the explorer absolute URL.
   *
   * @return the explorerUrl
   */
  public String getExplorerUrl() {
    return explorerUri == null ? null : explorerUri.toString();
  }

  /**
   * Gets the explorer page URI.
   *
   * @return the explorer URI
   */
  public URI getExplorerUri() {
    return explorerUri;
  }

  /**
   * Gets the download url.
   *
   * @return the download url
   */
  public String getDownloadUrl() {
    return downloadUrl;
  }

  /**
   * Gets the document type.
   *
   * @return the documentType
   */
  public String getDocumentType() {
    return documentType;
  }

  /**
   * Gets the document.
   *
   * @return the config
   */
  public Document getDocument() {
    return document;
  }

  /**
   * Gets the openedTime.
   *
   * @return the openedTime
   */
  public Long getOpenedTime() {
    return openedTime;
  }

  /**
   * Gets the closedTime.
   *
   * @return the closedTime
   */
  public Long getClosedTime() {
    return closedTime;
  }

  /**
   * Sets the openedTime.
   *
   * @param openedTime the openedTime
   */
  public void setOpenedTime(Long openedTime) {
    this.openedTime = openedTime;
  }

  /**
   * Sets the closedTime.
   *
   * @param closedTime the closedTime
   */
  public void setClosedTime(Long closedTime) {
    this.closedTime = closedTime;
  }

  /**
   * Sets the editorPage.
   *
   * @param editorPage the editorPage
   */
  protected void setEditorPage(EditorPage editorPage) {
    this.editorPage = editorPage;
  }

  /**
   * Sets the editor url.
   *
   * @param url the new editor url
   */
  protected void setEditorUrl(String url) {
    this.editorUrl = url;
  }

  /**
   * Gets the editor config.
   *
   * @return the editor
   */
  public Editor getEditorConfig() {
    return editorConfig;
  }

  /**
   * Sets the previous modified.
   *
   * @param previousModified the new previous modified
   */
  public void setPreviousModified(Calendar previousModified) {
    this.previousModified.set(previousModified);
  }

  /**
   * Gets the previous modified.
   *
   * @return the previous modified
   */
  public Calendar getPreviousModified() {
    return this.previousModified.get();
  }

  /**
   * Sets the same modifier.
   *
   * @param samemodifier the new same modifier
   */
  public void setSameModifier(Boolean samemodifier) {
    this.sameModifier.set(samemodifier);
  }

  /**
   * Gets the same modifier.
   *
   * @return the same modifier
   */
  public Boolean getSameModifier() {
    return this.sameModifier.get();
  }


  /**
   * Gets the backTo.
   *
   * @return the backTo
   */
  public String getBackTo() {
    return backTo;
  }

  /**
   * Sets the backTo.
   *
   * @param backTo the backTo
   */
  public void setBackTo(String backTo) {
    this.backTo = backTo;
  }

  /**
   * Tells whether the document is shared by name with the user this
   * configuration was made for: the editor's back button then takes a user who
   * cannot browse the document's folder to their Shared folder, rather than to
   * the restricted page.
   *
   * @return true when the document is shared with the user
   */
  public Boolean isSharedWithUser() {
    return sharedWithUser;
  }

  /**
   * Sets whether the document is shared by name with the user this
   * configuration was made for.
   *
   * @param sharedWithUser true when the document is shared with the user
   */
  public void setSharedWithUser(boolean sharedWithUser) {
    this.sharedWithUser = sharedWithUser;
  }

  /**
   * Create a copy of a viewer configuration for a visitor without an account,
   * without its path field and its explorer page link. Its download link is the
   * one that names the document by its id, which a visitor uses with the
   * anonymous read right that shows it the document.
   *
   * @return {@link Config} an instance of config similar to this viewer
   *         configuration but without its path field and its explorer page
   *         link
   */
  public Config forVisitor() {
    return copyWithout(idDownloadUrl(), null);
  }

  /**
   * Create a copy of a viewer configuration for a signed-in user who cannot
   * browse the folder of the document, without its path field and its
   * explorer page link. Its download link is the one that names the document
   * by its id.
   *
   * @return {@link Config} an instance of config similar to this viewer
   *         configuration but without its path field and its explorer page
   *         link
   */
  public Config forReaderWithoutLocation() {
    return copyWithout(idDownloadUrl(), null).withoutFolder(null);
  }

  private String idDownloadUrl() {
    return downloadUrl == null || platformRestUrl == null ? null
                                                          : new StringBuilder(platformRestUrl).append("/onlyoffice/editor/download/")
                                                                                              .append(workspace)
                                                                                              .append('/')
                                                                                              .append(docId)
                                                                                              .toString();
  }

  /**
   * Create a copy of this configuration whose document info does not name the
   * parent folder of the document: the folder is replaced by the hidden folder
   * mark. The token is signed again over the changed document when a secret is
   * given.
   *
   * @param documentserverSecret the document server secret, <code>null</code>
   *          or blank to keep the token as it is
   * @return {@link Config} a copy that does not reveal the parent folder
   */
  public Config withoutFolder(String documentserverSecret) {
    return withoutFolder(documentserverSecret, null);
  }

  /**
   * Create a copy of this configuration whose document info does not name the
   * parent folder of the document, and whose display path is the given one,
   * computed for the user it is given to (so it names no folder the user
   * cannot browse). The token is signed again over the changed document when a
   * secret is given.
   *
   * @param documentserverSecret the document server secret, <code>null</code>
   *          or blank to keep the token as it is
   * @param displayPath the display path of the user, <code>null</code> to keep
   *          the one of this configuration
   * @return {@link Config} a copy that does not reveal the parent folder
   */
  public Config withoutFolder(String documentserverSecret, String displayPath) {
    return withoutFolder(documentserverSecret, displayPath, null);
  }

  /**
   * Create a copy of this configuration whose document info does not name the
   * parent folder of the document, and whose display path and drive are the
   * given ones, computed for the user it is given to (so they name no folder,
   * space or group the user cannot browse). The token is signed again over the
   * changed document when a secret is given.
   *
   * @param documentserverSecret the document server secret, <code>null</code>
   *          or blank to keep the token as it is
   * @param displayPath the display path of the user, <code>null</code> to keep
   *          the one of this configuration
   * @param drive the drive of the user, empty when the user is not told the
   *          drive, <code>null</code> to keep the one of this configuration
   * @return {@link Config} a copy that does not reveal the parent folder
   */
  public Config withoutFolder(String documentserverSecret, String displayPath, String drive) {
    EditorPage page = editorPage;
    if (editorPage != null && (displayPath != null || drive != null)) {
      page = new EditorPage(editorPage.getComment(),
                            editorPage.getRenameAllowed(),
                            displayPath != null ? displayPath : editorPage.getDisplayPath(),
                            editorPage.getLastModifier(),
                            editorPage.getLastModified(),
                            drive != null ? drive : editorPage.getDrive());
    }
    Document hiddenDocument = document.withoutFolder();
    Config config = new Config(documentserverUrl,
                               platformRestUrl,
                               editorUrl,
                               explorerUri,
                               documentType,
                               workspace,
                               path,
                               downloadUrl,
                               page,
                               isActivity,
                               docId,
                               hiddenDocument,
                               editorConfig);
    config.token = token;
    config.backTo = backTo;
    config.sharedWithUser = sharedWithUser;
    SecretKey signingKey = DocumentServerTokens.signingKey(documentserverSecret);
    if (signingKey != null) {
      config.token = sign(signingKey, hiddenDocument, editorConfig, documentType);
    }
    return config;
  }

  /**
   * Tells whether the folder of the document cannot be browsed by the user
   * this configuration was created for.
   *
   * @return true when the folder cannot be browsed
   */
  public boolean restrictsDocumentLocation() {
    return editorConfig == null || !editorConfig.isCanAccessDocumentLocation();
  }

  /**
   * Gives the configuration a viewer of a document may receive: without its
   * path field and explorer page link, and with the download link that names
   * the document by its id, for a visitor without an account and for a user
   * who cannot browse the folder of the document; as created otherwise.
   *
   * @param config the viewer configuration as created
   * @param remoteUser the user name, null for a visitor without an account
   * @return {@link Config} the configuration to give to the viewer
   */
  public static Config forViewer(Config config, String remoteUser) {
    if (remoteUser == null) {
      return config.forVisitor().forBrowser();
    }
    return (config.restrictsDocumentLocation() ? config.forReaderWithoutLocation() : config).forBrowser();
  }

  /**
   * Gives the configuration an editor of a document may receive: without its
   * path field and explorer page link for a user who cannot browse the folder
   * of the document, as created otherwise.
   *
   * @param config the editor configuration as created
   * @return {@link Config} the configuration to give to the editor page
   */
  public static Config forEditor(Config config) {
    return (config.restrictsDocumentLocation() ? config.forReaderWithoutLocation() : config).forBrowser();
  }

  /**
   * Gives this configuration as a browser may receive it: its editor's user
   * carries no link to the document's file that the Document Server gave for
   * a save (EXO-93225), every other field kept. The configuration itself keeps
   * the link for the server's save paths.
   *
   * @return this configuration when its user holds no such link, a copy
   *         without it otherwise
   */
  private Config forBrowser() {
    Editor browserEditor = editorConfig == null ? null : editorConfig.forBrowser();
    if (browserEditor == editorConfig) {
      return this;
    }
    Config config = new Config(documentserverUrl,
                               platformRestUrl,
                               editorUrl,
                               explorerUri,
                               documentType,
                               workspace,
                               path,
                               downloadUrl,
                               editorPage,
                               isActivity,
                               docId,
                               document,
                               browserEditor);
    config.token = token;
    config.backTo = backTo;
    config.sharedWithUser = sharedWithUser;
    config.error = error;
    config.open = open;
    config.closing = closing;
    config.openedTime = openedTime;
    config.closedTime = closedTime;
    config.databaseId = databaseId;
    return config;
  }

  /**
   * Signs the token the Document Server reads a configuration from, over the
   * editor configuration as a browser may receive it: the token's payload is
   * readable by whoever holds it.
   */
  private static String sign(SecretKey signingKey, Document document, Editor editor, String documentType) {
    return Jwts.builder()
               .setSubject(JWT_SUBJECT)
               .claim(JWT_CLAIM_DOCUMENT, document)
               .claim(JWT_CLAIM_EDITOR_CONFIG, editor == null ? null : editor.forBrowser())
               .claim(JWT_CLAIM_DOCUMENT_TYPE, documentType)
               .signWith(signingKey)
               .compact();
  }

  private Config copyWithout(String keptDownloadUrl, URI keptExplorerUri) {
    Config config = new Config(documentserverUrl,
                               platformRestUrl,
                               editorUrl,
                               keptExplorerUri,
                               documentType,
                               workspace,
                               null,
                               keptDownloadUrl,
                               editorPage,
                               isActivity,
                               docId,
                               document,
                               editorConfig);
    config.token = token;
    config.backTo = backTo;
    config.sharedWithUser = sharedWithUser;
    return config;
  }

  /**
   * Create a copy of this editor but for another given user.
   * 
   * @param id {@link String}
   * @param name {@link String}
   * @param lang {@link String}
   * @param documentserverSecret the documentserverSecret
   * @return {@link Config} an instance of config similar to this but with
   *         another user in the editor
   */
  public Config forUser(String id, String name, String lang, String documentserverSecret) {
    Document userDocument = document.forUser(id, name, fileUrl(platformRestUrl, id, document.getKey()));
    Editor userEditor = editorConfig.forUser(id, name, lang, callbackUrl(platformRestUrl, id, document.getKey()));
    Config config = new Config(documentserverUrl,
                               platformRestUrl,
                               editorUrl,
                               explorerUri,
                               documentType,
                               workspace,
                               path,
                               downloadUrl,
                               editorPage,
                               isActivity,
                               docId,
                               userDocument,
                               userEditor);
    SecretKey signingKey = DocumentServerTokens.signingKey(documentserverSecret);
    if (signingKey != null) {
      config.setToken(sign(signingKey, userDocument, userEditor, documentType));
    }

    return config;
  }

  /**
   * Checks if is created.
   *
   * @return true, if is created
   */
  public boolean isCreated() {
    return open == null;
  }

  /**
   * Checks if is editor open.
   *
   * @return true, if is open
   */
  public boolean isOpen() {
    return open != null ? open.booleanValue() : false;
  }

  /**
   * Checks if is editor closed (including closing state).
   *
   * @return true, if is in closed or closing state
   */
  public boolean isClosed() {
    return open != null ? !open.booleanValue() : false;
  }

  /**
   * Checks if is editor currently closing (saving the document). A closing
   * state is a sub-form of closed state.
   *
   * @return true of document in closing (saving) state
   */
  public boolean isClosing() {
    return closing != null ? closing.booleanValue() : false;
  }

  /**
   * Mark this config as open: user opened this editor.
   */
  public void open() {
    this.open = new Boolean(true);
    this.closing = new Boolean(false);
    this.openedTime = System.currentTimeMillis();
  }

  public void setOpen(boolean open) {
    this.open=open;
  }

  /**
   * Mark this config as closing: user already closed this editor but document
   * not yet saved in the storage. This state is actual for last user who will
   * save the document submitted by the DS. Note that only already open editor
   * can be set to closing state, otherwise this method will have not effect.
   */
  public void closing() {
    if (open != null && open.booleanValue()) {
      this.open = new Boolean(false);
      this.closing = new Boolean(true);
      this.closedTime = System.currentTimeMillis();
    }
  }

  public void setClosing(boolean closing) {
    this.closing=closing;
  }

  /**
   * Mark this config as closed: the editor closed, if it was last user in the
   * editor, then its document should be saved in the storage.
   */
  public void closed() {
    this.open = new Boolean(false);
    this.closing = new Boolean(false);
    if (this.closedTime == null) {
      this.closedTime = System.currentTimeMillis();
    }
  }

  /**
   * Sets the error.
   *
   * @param error the new error
   */
  public void setError(String error) {
    this.error = error;
  }

  /**
   * Checks for error.
   *
   * @return true, if successful
   */
  public boolean hasError() {
    return this.error != null;
  }

  /**
   * Gets the error.
   *
   * @return the error
   */
  public String getError() {
    return this.error;
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public boolean equals(Object obj) {
    if (obj instanceof Config) {
      Config other = (Config) obj;
      return this.documentType.equals(other.documentType) && this.workspace.equals(other.workspace)
          && this.path.equals(other.path);
    }
    return false;
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public String toString() {
    StringBuilder s = new StringBuilder();
    s.append(documentType);
    s.append(' ');
    s.append(workspace);
    s.append(':');
    s.append(path);
    if (open != null) {
      s.append(" (");
      s.append(open.booleanValue() ? "open" : (closing.booleanValue() ? "closing" : "closed"));
      s.append(')');
    }
    return s.toString();
  }

  /**
   * Return this config as JSON string.
   *
   * @return the string
   * @throws JsonException the json exception
   */
  public String toJSON() throws JsonException {
    JsonGeneratorImpl gen = new JsonGeneratorImpl();
    return gen.createJsonObject(this).toString();
  }

  private void writeUTF(ObjectOutput out, String value) throws IOException {
    out.writeUTF(value == null ? EMPTY : value);
  }

  private void writeBoolean(ObjectOutput out, Boolean value) throws IOException {
    out.writeBoolean(value == null ? false : value);
  }

}
