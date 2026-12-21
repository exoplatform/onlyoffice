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

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.NoSuchElementException;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import javax.jcr.AccessDeniedException;
import javax.jcr.Item;
import javax.jcr.ItemNotFoundException;
import javax.jcr.NoSuchWorkspaceException;
import javax.jcr.Node;
import javax.jcr.PathNotFoundException;
import javax.jcr.Property;
import javax.jcr.RepositoryException;
import javax.jcr.Session;
import javax.jcr.Value;
import javax.jcr.ValueFormatException;
import javax.jcr.lock.Lock;
import javax.jcr.observation.Event;
import javax.jcr.observation.EventIterator;
import javax.jcr.observation.ObservationManager;

import org.apache.commons.io.IOUtils;
import org.apache.commons.io.input.AutoCloseInputStream;
import org.apache.commons.lang3.StringUtils;
import org.apache.tomcat.util.buf.HexUtils;
import org.exoplatform.services.jcr.ext.utils.VersionHistoryUtils;
import org.json.JSONObject;
import org.picocontainer.Startable;

import org.exoplatform.commons.api.settings.SettingService;
import org.exoplatform.commons.api.settings.SettingValue;
import org.exoplatform.commons.api.settings.data.Context;
import org.exoplatform.commons.api.settings.data.Scope;
import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.commons.utils.MimeTypeResolver;
import org.exoplatform.container.ExoContainer;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.container.PortalContainer;
import org.exoplatform.container.component.ComponentPlugin;
import org.exoplatform.container.configuration.ConfigurationException;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.container.xml.PropertiesParam;
import org.exoplatform.documents.service.RecycleBinService;
import org.exoplatform.ecm.utils.lock.LockUtil;
import org.exoplatform.ecm.utils.text.Text;
import org.exoplatform.ecm.utils.permission.PermissionUtil;
import org.exoplatform.services.wcm.utils.Utils;
import org.exoplatform.onlyoffice.Config.Editor;
import org.exoplatform.onlyoffice.constant.DocumentServerOperation;
import org.exoplatform.onlyoffice.jcr.NodeFinder;
import org.exoplatform.onlyoffice.jpa.EditorConfigStorage;
import org.exoplatform.onlyoffice.jpa.storage.cache.CachedEditorConfigStorage;
import org.exoplatform.onlyoffice.model.VersionNode;
import org.exoplatform.portal.application.PortalRequestContext;
import org.exoplatform.portal.config.UserACL;
import org.exoplatform.portal.config.UserPortalConfigService;
import org.exoplatform.portal.config.model.PortalConfig;
import org.exoplatform.portal.localization.LocaleContextInfoUtils;
import org.exoplatform.portal.mop.SiteType;
import org.exoplatform.portal.mop.service.LayoutService;
import org.exoplatform.services.cache.CacheService;
import org.exoplatform.services.cache.ExoCache;
import org.exoplatform.services.cms.BasePath;
import org.exoplatform.services.cms.documents.DocumentService;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.cms.drives.DriveData;
import org.exoplatform.services.cms.drives.ManageDriveService;
import org.exoplatform.services.cms.lock.LockService;
import org.exoplatform.services.cms.mimetype.DMSMimeTypeResolver;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.core.nodetype.ExtendedNodeTypeManager;
import org.exoplatform.services.jcr.core.nodetype.NodeTypeDataManager;
import org.exoplatform.services.jcr.ext.ActivityTypeUtils;
import org.exoplatform.services.jcr.ext.app.SessionProviderService;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.jcr.ext.hierarchy.NodeHierarchyCreator;
import org.exoplatform.services.jcr.impl.core.NodeImpl;
import org.exoplatform.services.listener.ListenerService;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.organization.Group;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.User;
import org.exoplatform.services.resources.LocaleContextInfo;
import org.exoplatform.services.resources.LocalePolicy;
import org.exoplatform.services.security.Authenticator;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.IdentityRegistry;
import org.exoplatform.services.wcm.core.NodetypeConstant;
import org.exoplatform.services.wcm.utils.WCMCoreUtils;
import org.exoplatform.social.core.activity.model.ExoSocialActivity;
import org.exoplatform.social.core.activity.model.ExoSocialActivityImpl;
import org.exoplatform.social.core.identity.provider.OrganizationIdentityProvider;
import org.exoplatform.social.core.manager.ActivityManager;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.web.application.RequestContext;


/**
 * Service implementing {@link OnlyofficeEditorService} and {@link Startable}.
 * This component handles interactions with Onlyoffice Document Server and
 * related eXo user states.<br>
 * Created by The eXo Platform SAS.
 * 
 * @author <a href="mailto:pnedonosko@exoplatform.com">Peter Nedonosko</a>
 * @version $Id: OnlyofficeEditorServiceImpl.java 00000 Jan 31, 2016 pnedonosko
 *          $
 */
public class OnlyofficeEditorServiceImpl implements OnlyofficeEditorService, Startable {

  /** The Constant LOG. */
  protected static final Log     LOG                      = ExoLogger.getLogger(OnlyofficeEditorServiceImpl.class);

  /** The Constant UTF_8. */
  private static final String    UTF_8                    = "utf-8";

  public static final String SPACE_APP_ID = "exosocial:spaces";

  /** The Constant RANDOM. */
  protected static final Random  RANDOM                   = new Random();

  /** The Constant CONFIG_DS_HOST. */
  public static final String     CONFIG_DS_HOST           = "documentserver-host";

  /** The Constant CONFIG_DS_SCHEMA. */
  public static final String     CONFIG_DS_SCHEMA         = "documentserver-schema";

  /** The Constant CONFIG_DS_ACCESS_ONLY. */
  public static final String     CONFIG_DS_ACCESS_ONLY    = "documentserver-access-only";

  /** The Constant CONFIG_DS_SECRET. */
  public static final String     CONFIG_DS_SECRET         = "documentserver-secret";

  /** Retention for closed editor configs kept to handle late OnlyOffice callbacks. */
  public static final String     CONFIG_CLOSED_CONFIG_RETENTION_MS = "editor-config-closed-retention-ms";

  /** Default closed config retention: two hours. */
  protected static final long    DEFAULT_CLOSED_CONFIG_RETENTION_MS = 2 * 60 * 60 * 1000L;

  /**
   * Maximum number of expired closed configs one editor opening purges, oldest
   * first, so that a large set of configs expiring together is purged over
   * several openings rather than in one user request.
   */
  protected static final int     CLOSED_CONFIGS_PURGE_BATCH = 100;

  /**
   * The error recorded on a config closed because its document's content was
   * written outside its editor session: a late open callback of its key does
   * not reactivate it.
   */
  protected static final String  CONTENT_UPDATED_OUTSIDE_EDITOR = EditorConfigStorage.CONTENT_UPDATED_OUTSIDE_EDITOR;

  /**
   * The document key of the editor session whose content this thread is writing
   * to the document ({@link #download(DocumentStatus)}), so that the write does
   * not close that session's configs.
   */
  private static final ThreadLocal<String> EDITOR_WRITE_KEY = new ThreadLocal<>();

  /**
   * The write key of a save, final or forced, of a session that a content write outside
   * the editor superseded: its content goes to the version history and the
   * head is written back, so the sessions opened since keep their content.
   */
  private static final String              SUPERSEDED_SESSION_WRITE_KEY = "superseded-session-save";

  /** The document property holding its last modification date. */
  private static final String              EXO_LAST_MODIFIED_DATE       = "exo:lastModifiedDate";

  /** The property of a frozen node that holds the uuid of its versioned node. */
  private static final String              JCR_FROZEN_UUID              = "jcr:frozenUuid";

  /** The document property marking a version saved by the editor. */
  private static final String              EOO_ONLYOFFICE_VERSION       = "eoo:onlyofficeVersion";

  /**
   * The keys a superseded session's save leaves open: the sessions active when
   * it starts, which hold the written content.
   */
  private static final ThreadLocal<Set<String>> SUPERSEDED_SAVE_KEPT_KEYS = new ThreadLocal<>();

  /**
   * Configuration key for Document Server's allowed hosts in requests from a DS
   * to eXo side.
   */
  public static final String     CONFIG_DS_ALLOWEDHOSTS   = "documentserver-allowedhosts";

  /** The Constant HTTP_PORT_DELIMITER. */
  protected static final char    HTTP_PORT_DELIMITER      = ':';

  /** The hidden folder */
  protected static final String  HIDDEN_FOLDER            = "...";

  /** The date format for Last Edited in editor bar */
  protected static final String  LAST_EDITED_DATE_FORMAT  = "dd.MM.yyyy HH:mm";

  /** The Constant TYPE_TEXT. */
  protected static final String  TYPE_TEXT                = "word";

  private static final String TYPE_PDF = "pdf";

  /** The Constant TYPE_SPREADSHEET. */
  protected static final String  TYPE_SPREADSHEET         = "cell";

  /** The Constant TYPE_PRESENTATION. */
  protected static final String  TYPE_PRESENTATION        = "slide";

  /** The Constant DEFAULT_NAME. **/
  protected static final String  DEFAULT_NAME             = "untitled";

  /** The Constant RELATION_PROP. **/
  protected static final String  RELATION_PROP            = "exo:relation";

  /** The Consant FILE_EXPLORER_URL_SYNTAX. **/
  protected static final Pattern FILE_EXPLORER_URL_SYNTAX = Pattern.compile("([^:/]+):(/.*)");

  /** The Constant LOCK_WAIT_ATTEMTS. */
  protected static final int     LOCK_WAIT_ATTEMTS        = 20;

  /** The Constant LOCK_WAIT_TIMEOUT. */
  protected static final long    LOCK_WAIT_TIMEOUT        = 250;

  /** The Constant EMPTY_TEXT. */
  protected static final String  EMPTY_TEXT               = "".intern();

  /**
   * The path of the Document Server's command service. ONLYOFFICE Docs 10.0
   * also serves it at {@code /command}, but a reverse proxy that routes the
   * Document Server by path may forward {@code /coauthoring/} and not
   * {@code /command}.
   */
  protected static final String  COMMAND_SERVICE_PATH     = "/coauthoring/CommandService.ashx";

  /** The Constant CACHE_NAME. */
  public static final String     CACHE_NAME               = "onlyoffice.EditorCache".intern();

  /** The Constant VIEWER_CACHE_NAME. */
  public static final String     VIEWER_CACHE_NAME        = "onlyoffice.ViewerCache".intern();

  /**
   * NewDocumentTypesConfig.
   */
  public static class DocumentTypesConfig {

    /** The mime types. */
    protected List<String> mimeTypes;

    /**
     * Gets the mime types.
     *
     * @return the mime types
     */
    public List<String> getMimeTypes() {
      return mimeTypes;
    }

    /**
     * Sets the mime types.
     *
     * @param mimeTypes the new mime types
     */
    public void setMimeTypes(List<String> mimeTypes) {
      this.mimeTypes = mimeTypes;
    }
  }

  /**
   * The Class LockState.
   */
  class LockState {

    /** The lock token. */
    final String lockToken;

    /** The lock. */
    final Lock   lock;

    /**
     * Instantiates a new lock state.
     *
     * @param lockToken the lock token
     */
    LockState(String lockToken) {
      super();
      this.lockToken = lockToken;
      this.lock = null;
    }

    /**
     * Instantiates a new lock state.
     *
     * @param lock the lock
     */
    LockState(Lock lock) {
      super();
      this.lockToken = null;
      this.lock = lock;
    }

    /**
     * Instantiates a new lock state.
     */
    LockState() {
      super();
      this.lockToken = null;
      this.lock = null;
    }

    /**
     * Check if was locked by this editor service.
     *
     * @return true, if successful
     */
    boolean wasLocked() {
      return lock != null;
    }

    /**
     * Check can edit a document associated with this lock.
     *
     * @return true, if successful
     */
    boolean canEdit() {
      return lock != null || lockToken != null;
    }
  }

  /** The jcr service. */
  protected final RepositoryService                               jcrService;

  /** The session providers. */
  protected final SessionProviderService                          sessionProviders;

  /** The identity registry. */
  protected final IdentityRegistry                                identityRegistry;

  /** The finder. */
  protected final NodeFinder                                      finder;

  /** The organization. */
  protected final OrganizationService                             organization;

  /** The authenticator. */
  protected final Authenticator                                   authenticator;

  /** The document service. */
  protected final DocumentService                                 documentService;

  /** The lock service. */
  protected final LockService                                     lockService;

  /** The listener service. */
  protected final ListenerService                                 listenerService;

  /** The trash service. */
  protected final TrashService                                    trashService;

  /** The space service. */
  protected final SpaceService                                    spaceService;

  /** The activity manager. */
  protected final ActivityManager                                 activityManager;

  /** The node hierarchy creator. */
  protected final NodeHierarchyCreator                            hierarchyCreator;

  /** The manage drive service */
  protected final ManageDriveService                              manageDriveService;

  /** Cache of Editing documents. */
  protected final CachedEditorConfigStorage cachedEditorConfigStorage;

  /** Cache of Viewing documents. */
  protected final ExoCache<String, ConcurrentMap<String, Config>> viewerCache;

  /** Lock for updating Editing documents cache. */
  protected final ReentrantLock                                   activeLock = new ReentrantLock();

  /** The config. */
  protected final Map<String, String>                             config;

  /** The upload url. */
  protected final String                                          uploadUrl;

  /** The documentserver host name. */
  protected final String                                          documentserverHostName;

  /** The documentserver url. */
  protected final String                                          documentserverUrl;

  /** The document command service url. */
  protected final String                                          commandServiceUrl;

  protected final String                                          convertUrl;

  /** The ONLYOFFICE Document Builder (docbuilder) HTTP API url. */
  protected final String                                          docbuilderUrl;

  /**
   * Time-to-live of a short-lived, single-use asset staged in-memory to be
   * fetched by the Document Server during a Document Builder run (script, the
   * existing file being modified, images).
   */
  protected static final long                                     DOCBUILDER_ASSET_TTL_MS = 120000L;

  /**
   * The URL the Document Server reaches this node at, to fetch the assets this
   * node staged for a Document Builder run. They stay in this node's memory,
   * and the fetch carries no user session a balancer could route by: in a
   * cluster, each node sets its own URL. Defaults to {@code exo.base.url}.
   */
  public static final String                                      DOCBUILDER_NODE_URL_PROPERTY = "onlyoffice.docbuilder.nodeUrl";

  private static final String                                     AUTHORIZATION_HEADER    = "Authorization";

  private static final String                                     BEARER_PREFIX           = "Bearer ";

  /** What the caller of a Document Builder run gets when the Document Server's answer or transport fails. */
  private static final String                                     DOCBUILDER_FAILED_MSG   =
                                                                                          "The document could not be processed by the document server.";

  /** Stands for an {@code error} of a Document Builder answer that is not a number. */
  private static final int                                            NOT_AN_ERROR_CODE       = Integer.MIN_VALUE;

  /**
   * In-memory registry of short-lived, single-use assets served to the Document
   * Server for Document Builder runs, keyed by an unguessable random key. Each
   * entry is removed on first fetch (single-use) or when it expires, and is
   * served through the SAME host-restricted, {@code validateToken}-guarded
   * {@code /onlyoffice/editor/content/{userId}/{key}} endpoint as the editor
   * content (no new / unauthenticated file endpoint is introduced).
   */
  protected final Map<String, StagedAsset>                        docBuilderAssets        = new ConcurrentHashMap<>();

  /** The document server secret. */
  protected final String                                          documentserverSecret;

  /** Signs and validates the tokens exchanged with the document server. */
  protected final DocumentServerTokens                            documentServerTokens;

  /** The documentserver access only. */
  protected final boolean                                         documentserverAccessOnly;

  /** The group drives path in JCR. */
  protected final String                                          groupsPath;

  /** The user drives paths in JCR. */
  protected final String                                          usersPath;

  /** The documentserver allowed hosts (can be empty if not configured). */
  protected final Set<String>                                     documentserverAllowedhosts;

  /** The file types. */
  protected final Map<String, String>                             fileTypes  = new ConcurrentHashMap<String, String>();

  /** The listeners. */
  protected final ConcurrentLinkedQueue<OnlyofficeEditorListener> listeners  =
                                                                            new ConcurrentLinkedQueue<OnlyofficeEditorListener>();

  /** The document type plugin. */
  protected DocumentTypePlugin                                    documentTypePlugin;

  /**
   * Cloud Drive service with storage in JCR and with managed features.
   *
   * @param jcrService {@link RepositoryService}
   * @param sessionProviders {@link SessionProviderService}
   * @param identityRegistry the identity registry
   * @param finder the finder
   * @param organization the organization
   * @param authenticator the authenticator
   * @param cacheService the cache service
   * @param documentService the document service (ECMS)
   * @param lockService the lock service
   * @param listenerService the listener service
   * @param trashService the trashService
   * @param spaceService the spaceService
   * @param activityManager the activityManager
   * @param manageDriveService the manageDriveService
   * @param hierarchyCreator the hierarchyCreator
   * @param params the params
   * @throws ConfigurationException the configuration exception
   */
  public OnlyofficeEditorServiceImpl(RepositoryService jcrService,
                                     SessionProviderService sessionProviders,
                                     IdentityRegistry identityRegistry,
                                     NodeFinder finder,
                                     OrganizationService organization,
                                     Authenticator authenticator,
                                     CacheService cacheService,
                                     DocumentService documentService,
                                     LockService lockService,
                                     ListenerService listenerService,
                                     TrashService trashService,
                                     SpaceService spaceService,
                                     ActivityManager activityManager,
                                     ManageDriveService manageDriveService,
                                     NodeHierarchyCreator hierarchyCreator,
                                     CachedEditorConfigStorage cachedEditorConfigStorage,
                                     InitParams params)
      throws ConfigurationException {
    this.jcrService = jcrService;
    this.sessionProviders = sessionProviders;
    this.identityRegistry = identityRegistry;
    this.finder = finder;
    this.organization = organization;
    this.authenticator = authenticator;
    this.documentService = documentService;
    this.lockService = lockService;
    this.listenerService = listenerService;
    this.trashService = trashService;
    this.spaceService = spaceService;
    this.activityManager = activityManager;
    this.cachedEditorConfigStorage = cachedEditorConfigStorage;
    this.viewerCache = cacheService.getCacheInstance(VIEWER_CACHE_NAME);
    this.hierarchyCreator = hierarchyCreator;
    this.manageDriveService = manageDriveService;

    initFileTypes();
    // configuration
    PropertiesParam param = params.getPropertiesParam("editor-configuration");

    if (param != null) {
      config = Collections.unmodifiableMap(param.getProperties());
    } else {
      throw new ConfigurationException("Property parameters editor-configuration required.");
    }

    String dsSchema = config.get(CONFIG_DS_SCHEMA);
    String dsHost = config.get(CONFIG_DS_HOST);
    this.documentserverHostName = getDocumentserverHost(dsSchema, dsHost);
    // base parameters for API
    StringBuilder documentserverUrl = new StringBuilder();
    documentserverUrl.append(dsSchema);
    documentserverUrl.append("://");
    documentserverUrl.append(dsHost);

    this.uploadUrl = new StringBuilder(documentserverUrl).append("/FileUploader.ashx").toString();
    this.convertUrl = new StringBuilder(documentserverUrl).append("/converter").toString();
    this.documentserverUrl = new StringBuilder(documentserverUrl).append("/web-apps/").toString();
    this.commandServiceUrl = new StringBuilder(documentserverUrl).append(COMMAND_SERVICE_PATH).toString();
    this.docbuilderUrl = new StringBuilder(documentserverUrl).append("/docbuilder").toString();
    this.documentserverAccessOnly = Boolean.parseBoolean(config.get(CONFIG_DS_ACCESS_ONLY));
    this.documentserverSecret = config.get(CONFIG_DS_SECRET);
    this.documentServerTokens = new DocumentServerTokens(documentserverSecret);
    this.documentserverAllowedhosts = getDocumentserverAllowedHosts(config.get(CONFIG_DS_ALLOWEDHOSTS));

    this.usersPath = hierarchyCreator.getJcrPath(BasePath.CMS_USERS_PATH);
    this.groupsPath = hierarchyCreator.getJcrPath(BasePath.CMS_GROUPS_PATH);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public void addListener(OnlyofficeEditorListener listener) {
    this.listeners.add(listener);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public void removeListener(OnlyofficeEditorListener listener) {
    this.listeners.remove(listener);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public Config getEditor(String userId, String workspace, String path) throws OnlyofficeEditorException, RepositoryException {
    Node node = getDocument(workspace, path);
    if (node != null && node.isNodeType("mix:referenceable")) {
      return getEditor(userId, node.getUUID(), false);
    }
    return null;
  }

  /**
   * {@inheritDoc}
   */
  public Config getEditorByKey(String userId, String key) throws OnlyofficeEditorException, RepositoryException {
    Map<String, Config> configs = cachedEditorConfigStorage.getConfigsByKey(key);
    if (configs != null && !configs.isEmpty()) {
      Config config = configs.get(userId);
      if (config != null) {
        validateUser(userId, config);
        return config;
      }
    }
    return null;
  }

  /**
   * Gets the editor.
   *
   * @param userId the user id
   * @param docId the node docId
   * @param createCoEditing if <code>true</code> and has no editor for given
   *          user, create a copy for co-editing if document already editing by
   *          other users
   * @return the editor
   * @throws OnlyofficeEditorException the onlyoffice editor exception
   */
  protected Config getEditor(String userId, String docId, boolean createCoEditing) throws OnlyofficeEditorException {
    Map<String, Config> configs = cachedEditorConfigStorage.getActiveConfigsByDocId(docId);
    if (configs != null && !configs.isEmpty()) {
      Config config = configs.get(userId);
      if (config != null && createCoEditing && configs.size() > 1) {
        String documentKey = config.getDocument().getKey();
        Config userConfig = config;
        boolean keyMatchesAnother = configs.values()
                                           .stream()
                                           .filter(c -> c != userConfig)
                                           .anyMatch(c -> c.getDocument().getKey().equals(documentKey));
        if (!keyMatchesAnother) {
          cachedEditorConfigStorage.deleteConfig(List.of(documentKey, config.getDocId()), config);
          configs.remove(userId);
          config = null;
        }
      }
      DocumentStatus.Builder statusBuilder = new DocumentStatus.Builder();
      statusBuilder.users(new String[] { userId });
      if (config == null && createCoEditing) {
        // copy editor for this user from another entry in the configs map,
        // preferring a config whose user is in the Document Server session,
        // so that an active config nobody opened never decides the key the
        // co-editors join
        try {
          Config another = configs.values()
                                  .stream()
                                  .filter(Config::isOpen)
                                  .findFirst()
                                  .orElseGet(() -> configs.values().iterator().next());
          User user = getUser(userId); // and use this user language
          if (user != null) {
            config = another.forUser(user.getUserName(), user.getDisplayName(), getUserLanguage(userId), documentserverSecret);
            Config existing = configs.putIfAbsent(userId, config);
            if (existing == null) {
              // need update the configs in the cache (for replicated cache)
              cachedEditorConfigStorage.saveConfig(List.of(config.getDocument().getKey(),config.getDocId()), config, true);
            } else {
              config = existing;
            }
            statusBuilder.config(config);
            statusBuilder.url(config.getEditorUrl());
            statusBuilder.key(config.getDocument().getKey());
            fireGet(statusBuilder.build());
          } else {
            LOG.warn("Attempt to obtain document editor (" + nodePath(another) + ") under not existing user " + userId);
            throw new BadParameterException("User not found for " + another.getDocument().getTitle());
          }
        } catch (NoSuchElementException e) { // if configs was cleaned by
                                             // closing all active editors
          config = null;
        }
      } else if (createCoEditing) {
        // otherwise: config already obtained
        statusBuilder.config(config);
        statusBuilder.url(config.getEditorUrl());
        statusBuilder.key(config.getDocument().getKey());
        fireGet(statusBuilder.build());
      }

      return config; // can be null
    }
    return null;
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public Config createEditor(String schema,
                             String host,
                             int port,
                             String userId,
                             String workspace,
                             String docId, String mode) throws OnlyofficeEditorException, RepositoryException {
    cleanupExpiredClosedConfigs();
    if (workspace == null) {
      workspace = jcrService.getCurrentRepository().getConfiguration().getDefaultWorkspaceName();
    }
    // XXX to let REST EditorService work with paths
    if (docId.startsWith("/")) {
      // it's path as docId
      docId = initDocument(workspace, docId);
    }
    Node node = getDocumentById(workspace, docId);
    String path = node.getPath();
    // A document in the trash is only viewed, from its Recycle Bin
    if (trashService.isInTrash(node)) {
      throw new DocumentNotFoundException("The document is in the trash. docId: " + docId + ", workspace: " + workspace);
    }

    // only nt:file are supported for online edition
    if (!node.isNodeType(NodetypeConstant.NT_FILE)) {
      throw new OnlyofficeEditorException("Document should be a nt:file node: " + nodePath(workspace, path));
    }
    if (!canEditDocument(node)) {
      throw new OnlyofficeEditorException("Cannot edit document: " + nodePath(workspace, path));
    }
    // Whether the document is downloaded and printed is decided at each
    // opening, for a new config as for one already there (EXO-93225)
    boolean suspended = isSuspendDownloadDocument();
    boolean keptInside = isDocumentKeptInside(node);
    Config config = getEditor(userId, docId, true);
    if (config == null) {
      // we should care about concurrent calls here
      activeLock.lock();
      try {
        Map<String, Config> configs = cachedEditorConfigStorage.getActiveConfigsByDocId(docId);
        if (configs != null && !configs.isEmpty()) {
          config = getEditor(userId, docId, true);
          if (config == null) {
            // it's unexpected state as existing map SHOULD contain a config and
            // it must be copied for given user in getEditor(): client will need
            // to retry the operation
            throw new ConflictException("Cannot obtain configuration for already existing editor");
          }
          decideDownload(config, suspended, keptInside);
          // FYI mapping by unique file key should be done by the thread that
          // created this existing map
        } else {
          // Build a new editor config and document key
          User user = getUser(userId);

          String fileType = fileType(node);
          String docType = documentType(fileType);

          Config.Builder builder = Config.editor(documentserverUrl, docType, workspace, path, docId);
          builder.owner(userId);
          builder.fileType(fileType);
          builder.uploaded(nodeCreated(node));
          builder.displayPath(getDisplayPath(node, userId));
          builder.comment(nodeComment(node));
          builder.drive(getDrive(node));
          builder.mode(mode);
          builder.setRestrictedDownload(suspended);
          builder.keptInside(keptInside);
          builder.renameAllowed(canRenameDocument(node));
          builder.isActivity(ActivityTypeUtils.getActivityId(node) != null);
          try {
            builder.folder(node.getParent().getName());
          } catch (AccessDeniedException e) {
            // TODO Current user has no permissions to read the document parent
            // - it can be an usecase of shared file.
            // As folder is a text used for "Location" in document info in
            // Onlyoffice, we could guess something like "John Anthony's document"
            // or "Product Team document" for sharing from personal docs and a
            // space respectively.
            String owner;
            try {
              owner = node.getProperty("exo:owner").getString();
            } catch (PathNotFoundException oe) {
              owner = "?";
            }
            LOG.warn("Cannot read document parent node: "
                + nodePath(workspace, node.getPath() + ". Owner: " + owner + ". Error: " + e.getMessage()));
            builder.folder(EMPTY_TEXT); // can be empty for Onlyoffice, will
                                        // mean a root folder
          }
          builder.lang(getUserLanguage(userId));
          builder.title(nodeTitle(node));
          builder.userId(user.getUserName());
          builder.userName(user.getDisplayName());
          builder.lastModifier(getLastModifier(node));
          builder.lastModified(getLastModified(node));
          String key = generateId(workspace, path).toString();

          builder.key(key);
          StringBuilder platformUrl = platformUrl(schema, host, port);

          // REST URL for file and callback URLs fill be generated respectively
          // the platform URL and actual user
          builder.generateUrls(new StringBuilder(platformUrl).append('/')
                                                             .append(PortalContainer.getCurrentRestContextName())
                                                             .toString());
          // editor page URL
          builder.editorUrl(new StringBuilder(platformUrl).append(editorURLPath(docId)).toString());
          // ECMS explorer page URL
          String ecmsPageLink = explorerLink(path);
          builder.explorerUri(explorerUri(schema, host, port, ecmsPageLink));
          builder.secret(documentserverSecret);
          builder.canAccessDocumentLocation(canAccessDocumentLocation(node, userId));

          config = builder.build();

          // mapping by unique file key for updateDocument()
          cachedEditorConfigStorage.saveConfig(List.of(key,docId),config,true);
        }
      } finally {
        activeLock.unlock();
      }
      DocumentStatus status = new DocumentStatus.Builder().config(config)
                                                          .users(new String[] { userId })
                                                          .url(config.getEditorUrl())
                                                          .key(config.getDocument().getKey())
                                                          .build();

      fireCreated(status);
    } else {
      // Update fields
      config.getEditorPage().setDisplayPath(getDisplayPath(node, userId));
      config.getEditorPage().setRenameAllowed(canRenameDocument(node));
      config.getEditorPage().setComment(nodeComment(node));
      config.getEditorPage().setLastModifier(getLastModifier(node));
      config.getEditorPage().setLastModified(getLastModified(node));
      config.getEditorConfig().setCanAccessDocumentLocation(canAccessDocumentLocation(node, userId));
      decideDownload(config, suspended, keptInside);

      cachedEditorConfigStorage.saveConfig(config.getDocument().getKey(), config,false);
      cachedEditorConfigStorage.saveConfig(config.getDocId(),config,false);

    }
    if (!canAccessDocumentLocation(node, userId)) {
      // the cached configuration is shared by the co-editors: the user gets a
      // copy that does not name the parent folder, signed again, and the
      // display path computed for this user; outside the personal drives, the
      // copy names no drive either, as the drive is a space or a group
      String drive = node.getPath().startsWith(usersPath) ? null : "";
      Config userConfig = config.withoutFolder(documentserverSecret, getDisplayPath(node, userId), drive);
      userConfig.setSharedWithUser(isSharedWithUser(node, userId));
      return userConfig;
    }
    return config;
  }

  /**
   * Creates the viewer.
   *
   * @param schema the schema
   * @param host the host
   * @param port the port
   * @param userId the user id
   * @param workspace the workspace
   * @param docId the doc id
   * @return the config
   * @throws OnlyofficeEditorException the onlyoffice editor exception
   * @throws RepositoryException the repository exception
   */
  public Config createViewer(String schema,
                             String host,
                             int port,
                             String userId,
                             String workspace,
                             String docId) throws OnlyofficeEditorException, RepositoryException {

    if (workspace == null) {
      workspace = jcrService.getCurrentRepository().getConfiguration().getDefaultWorkspaceName();
    }
    // XXX to let REST EditorService work with paths
    if (docId.startsWith("/")) {
      // it's path as docId
      docId = initDocument(workspace, docId);
    }
    Node node;
    try {
      node = viewableNode(workspace, docId, userId);
    } catch (AccessDeniedException e) {
      // a document the user may not read is answered as one that does not exist
      throw new DocumentNotFoundException("The document not found with uuid: " + docId, e);
    }
    String path = node.getPath();
    // Only a document the user's Recycle Bin let them view is in the trash
    // here: it is read, never edited, downloaded or printed, and its viewer
    // offers no way back, the Recycle Bin staying open where it was opened
    // from. A version is in the trash as the document it versions is.
    boolean inBin = trashService.isInTrash(TrashedDocumentAccess.isVersion(node) ? TrashedDocumentAccess.versionedNode(node) : node);

    // only nt:file node or FrozenType node are supported for online edition
   if (!WCMCoreUtils.isNodeTypeOrFrozenType(node, NodetypeConstant.NT_FILE)) {
     throw new OnlyofficeEditorException("Document should be a nt:file node or FrozenType node: " + nodePath(workspace, path));
   }

    // Build a new editor config and document key
    // An anonymous visitor (public site viewer) comes with no user id: not
    // every organization service accepts a null user name (the in-memory
    // one throws), so none is looked up
    User user = userId == null ? null : getUser(userId);

    String fileType = fileType(node);
    String docType = documentType(fileType);

    Config.Builder builder = Config.editor(documentserverUrl, docType, workspace, path, docId);

    builder.owner(userId);
    builder.fileType(fileType);
    builder.lang(getUserLanguage(userId));
    builder.mode(OnlyofficeEditorService.VIEW_MODE);
    builder.title(nodeTitle(node));
    if (user != null) {
      builder.userId(user.getUserName());
      builder.userName(user.getDisplayName());
    }
    String key = generateId(workspace, path).toString();
    builder.key(key);
    StringBuilder platformUrl = platformUrl(schema, host, port);

    // REST URL for file and callback URLs fill be generated respectively
    // the platform URL and actual user
    builder.generateUrls(new StringBuilder(platformUrl).append('/')
                                                       .append(PortalContainer.getCurrentRestContextName())
                                                       .toString());

    // ECMS explorer page URL
    String ecmsPageLink = explorerLink(path);
    builder.explorerUri(explorerUri(schema, host, port, ecmsPageLink));
    builder.secret(documentserverSecret);
    if (!isSuspendDownloadDocument() && !inBin) {
      // editor page URL
      builder.editorUrl(new StringBuilder(platformUrl).append(editorURLPath(docId))
                                                      .append("&mode=")
                                                      .append(OnlyofficeEditorService.VIEW_MODE)
                                                      .toString());
      // A document of a space keeping its documents inside is read, never
      // downloaded nor printed (EXO-93225). One viewed from a Recycle Bin, or
      // while the download is suspended, is already only read, whatever its
      // space.
      boolean keptInside = isDocumentKeptInside(node);
      builder.keptInside(keptInside);
      if (!keptInside) {
        try {
          String downloadUrl = Utils.getDownloadRestServiceLink(node);
          builder.downloadUrl(new StringBuilder(platformUrl).append(downloadUrl).toString());
        } catch (Exception e) {
          LOG.warn("Cannot get download link for node {}", docId, e);
        }
      }
    } else {
      builder.setAllowEdition(false);
    }
    builder.canAccessDocumentLocation(canAccessDocumentLocation(node, userId));
    builder.sharedWithUser(isSharedWithUser(node, userId));
    builder.fromRecycleBin(inBin);

    Config config = builder.build();
    // Create users' config map and add first user
    ConcurrentHashMap<String, Config> configs = new ConcurrentHashMap<>();
    configs.put(userId != null ? userId : "__anonim", config);

    viewerCache.put(key, configs);
    viewerCache.put(docId, configs);
    return config;

  }

  /**
   * {@inheritDoc}
   */
  @Override
  public DocumentContent getContent(String userId, String key) throws OnlyofficeEditorException, RepositoryException {
    // Document Builder assets (script / existing file / images) are staged
    // in-memory and served through this same endpoint. They are single-use:
    // removed on first fetch. The host restriction and token validation are
    // enforced by the REST layer (canDownloadBy + validateToken) before we get
    // here, exactly as for the editor content below.
    StagedAsset staged = docBuilderAssets.remove(key);
    if (staged != null) {
      if (System.currentTimeMillis() > staged.expiresAt) {
        throw new BadParameterException("Document Builder asset expired or already consumed: " + key);
      }
      final String stagedMime = staged.mimeType;
      final InputStream stagedData = new ByteArrayInputStream(staged.data);
      return new DocumentContent() {
        @Override
        public String getType() {
          return stagedMime;
        }

        @Override
        public InputStream getData() {
          return stagedData;
        }
      };
    }
    // the content is served for the document key of a config only
    Map<String, Config> configs = configsOfDocumentKey(cachedEditorConfigStorage.getConfigsByKey(key), key);
    boolean viewMode = false;
    if (configs.isEmpty()) {
      configs = configsOfDocumentKey(viewerCache.get(key), key);
      viewMode = true;
    }
    if (!configs.isEmpty()) {
      if (userId.equals("null")) {
        userId = "__anonim";
      }
      Config config = configs.get(userId);
      if (config != null) {
        if (!userId.equals("__anonim")) {
          validateUser(userId, config);
        }

        // Use user session here:
        // remember real context state and session provider to restore them at
        // the end
        ConversationState contextState = ConversationState.getCurrent();
        SessionProvider contextProvider = sessionProviders.getSessionProvider(null);
        boolean handedOver = false;
        try {
          // We all the job under actual (requester) user here
          if (!setUserConvoState(userId)) {
            logError(userId, config.getPath(), config.getDocId(), config.getDocument().getKey(), "Cannot set conversation state");
            throw new OnlyofficeEditorException("Cannot set conversation state " + userId);
          }
          // work in user session, a document in the trash only as its
          // Recycle Bin lets the user view it
          Node node = viewableNode(config.getWorkspace(), config.getDocId(), "__anonim".equals(userId) ? null : userId);

//          if (viewMode) {
//            viewerCache.remove(key);
//            if (config.getDocId() != null) {
//              viewerCache.remove(config.getDocId());
//            }
//          }

          Node content = nodeContent(node);
          final String mimeType = content.getProperty("jcr:mimeType").getString();
          // data stream will be closed when EoF will be reached
          // the stream reads from the user's JCR session: that session's provider
          // stays open until the stream is closed (EoF included) and is closed
          // with it
          final SessionProvider userProvider = sessionProviders.getSessionProvider(null);
          final InputStream data = new AutoCloseInputStream(new FilterInputStream(content.getProperty(NodetypeConstant.JCR_DATA)
                                                                                         .getStream()) {
            @Override
            public void close() throws IOException {
              try {
                super.close();
              } finally {
                userProvider.close();
              }
            }
          });
          handedOver = true;

          return new DocumentContent() {
            @Override
            public String getType() {
              return mimeType;
            }

            @Override
            public InputStream getData() {
              return data;
            }
          };
        } finally {
          if (handedOver) {
            detachConvoState(contextState, contextProvider);
          } else {
            restoreConvoState(contextState, contextProvider);
          }
        }
      } else {
        throw new BadParameterException("User editor not found or already closed " + userId);
      }
    } else {
      throw new BadParameterException("File key not found " + key);
    }
  }

  /**
   * @param configs the configs a cache answered for a key, may be null
   * @param key the key the content is requested for
   * @return those of the configs whose document key is that key, none when no
   *         config qualifies
   */
  private static Map<String, Config> configsOfDocumentKey(Map<String, Config> configs, String key) {
    if (configs == null) {
      return Map.of();
    }
    Map<String, Config> ofKey = new HashMap<>();
    configs.forEach((userId, config) -> {
      if (key.equals(config.getDocument().getKey())) {
        ofKey.put(userId, config);
      }
    });
    return ofKey;
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public boolean canDownloadBy(String hostName) {
    if (documentserverAccessOnly) {
      // #19 support advanced configuration of DS's allowed hosts
      return documentserverHostName.equalsIgnoreCase(hostName) || documentserverAllowedhosts.contains(lowerCase(hostName));
    }
    return true;
  }

  /**
   * Grace period for retaining closed configs so late OnlyOffice callbacks can still be resolved.
   */
  protected long closedConfigRetentionMs() {
    String value = config.get(CONFIG_CLOSED_CONFIG_RETENTION_MS);
    if (StringUtils.isNotBlank(value)) {
      try {
        return Long.parseLong(value);
      } catch (NumberFormatException e) {
        LOG.warn("Invalid value for " + CONFIG_CLOSED_CONFIG_RETENTION_MS + ": " + value + ". Using default.");
      }
    }
    return DEFAULT_CLOSED_CONFIG_RETENTION_MS;
  }

  /**
   * Opportunistic cleanup of old closed configs
   */
  protected void cleanupExpiredClosedConfigs() {
    try {
      long expirationTime = System.currentTimeMillis() - closedConfigRetentionMs();
      int deleted = cachedEditorConfigStorage.deleteClosedConfigsBefore(expirationTime, CLOSED_CONFIGS_PURGE_BATCH).size();
      if (deleted > 0 && LOG.isDebugEnabled()) {
        LOG.debug("Deleted {} expired OnlyOffice editor configs", deleted);
      }
    } catch (Exception e) {
      LOG.warn("Cannot cleanup expired OnlyOffice editor configs", e);
    }
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public int closeUnopenedConversionConfigs() {
    return cachedEditorConfigStorage.closeUnopenedConversionConfigs();
  }

  /**
   * Resolve the config to use for a callback. OnlyOffice can send callbacks with
   * userdata.userId, users[0], or the callback URL user.
   */
  protected Config resolveStatusConfig(DocumentStatus status, Map<String, Config> configs) {
    String statusUserId = status.getUserId();
    if (StringUtils.isNotBlank(statusUserId)) {
      return configs.get(statusUserId);
    }

    String lastUserId = status.getLastUser();
    if (StringUtils.isNotBlank(lastUserId)) {
      return configs.get(lastUserId);
    }

    if (configs.size() == 1) {
      return configs.values().iterator().next();
    }
    return null;
  }

  protected String[] safeUsers(DocumentStatus status) {
    return status.getUsers() != null ? status.getUsers() : new String[0];
  }

  protected int activeConfigCount(Map<String, Config> configs) {
    if (configs == null || configs.isEmpty()) {
      return 0;
    }
    return (int) configs.values()
                        .stream()
                        .filter(c -> c != null && !c.isClosed())
                        .count();
  }

  /**
   * Mark every config for the key closed and retain it for late callbacks.
   */
  protected void closeConfigs(String key, Map<String, Config> configs) {
    if (configs == null || configs.isEmpty()) {
      return;
    }
    configs.values().forEach(c -> {
      if (c != null) {
        c.closed();
        cachedEditorConfigStorage.saveConfig(List.of(key, c.getDocId()), c, false);
      }
    });
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public void contentUpdatedOutsideEditor(String docId, String userId) {
    if (docId == null) {
      return;
    }
    String writingKey = EDITOR_WRITE_KEY.get();
    // during a superseded session's save, the sessions active when it started
    // hold the written content, which download() writes back right after: a
    // session opened meanwhile may hold the save's content, and is closed
    Set<String> keptKeys = SUPERSEDED_SESSION_WRITE_KEY.equals(writingKey) ? SUPERSEDED_SAVE_KEPT_KEYS.get() : null;
    Config closedConfig = null;
    // every active row, a user's older ones included: one hidden behind a row of
    // the writing key would be joined once that key closes
    for (Config activeConfig : cachedEditorConfigStorage.getAllActiveConfigsByDocId(docId)) {
      String configKey = activeConfig.getDocument().getKey();
      if (!configKey.equals(writingKey) && (keptKeys == null || !keptKeys.contains(configKey))) {
        activeConfig.setError(CONTENT_UPDATED_OUTSIDE_EDITOR);
        // a session reopened after a first close keeps that close's time: the
        // retention counts from this close, or the next opening purges a live session
        activeConfig.setClosedTime(System.currentTimeMillis());
        closeConfigs(activeConfig.getDocument().getKey(), Map.of(activeConfig.getDocId(), activeConfig));
        closedConfig = activeConfig;
      }
    }
    if (closedConfig != null) {
      LOG.info("Closed the editor configs of document {} after a content write outside the editor by {}", docId, userId);
      // the status key is the writing session's (null for a write outside any
      // editor): its editors hold the written content
      fireContentUpdatedOutsideEditor(new DocumentStatus.Builder().config(closedConfig)
                                                                  .key(writingKey)
                                                                  .userId(userId)
                                                                  .build());
    }
  }

  /**
   * Tells whether a config was closed because the document's content was
   * written outside its editor session: no callback of its key reopens it.
   *
   * @param config the config
   * @return true when its key is superseded by such a write
   */
  protected boolean isClosedByOutsideWrite(Config config) {
    return config.isClosed() && CONTENT_UPDATED_OUTSIDE_EDITOR.equals(config.getError());
  }

  /**
   * Records an editor error on a config, unless a content write outside the
   * editor closed it: its error is the marker that keeps its key from being
   * reopened ({@link #isClosedByOutsideWrite(Config)}).
   *
   * @param config the config
   * @param error the error
   */
  protected void setEditorError(Config config, String error) {
    if (!isClosedByOutsideWrite(config)) {
      config.setError(error);
    }
  }

  /**
   * Observes the content writes of the documents of the default workspace,
   * once they are saved, to close the editor sessions they leave stale
   * ({@link #contentUpdatedOutsideEditor(String, String)}). A write sets the
   * content ({@code PROPERTY_CHANGED}); a version restore re-creates it
   * ({@code PROPERTY_ADDED}), as does the creation of a document, which has no
   * editor session to close. The listener is
   * called on the saving thread, after the storage commit: a write by
   * {@link #download(DocumentStatus)} is told apart by its key.
   */
  protected void observeContentWrites() {
    Session session = null;
    try {
      String workspace = jcrService.getCurrentRepository().getConfiguration().getDefaultWorkspaceName();
      session = jcrService.getCurrentRepository().getSystemSession(workspace);
      ObservationManager observation = session.getWorkspace().getObservationManager();
      observation.addEventListener(events -> onContentWrites(workspace, events),
                                   Event.PROPERTY_ADDED | Event.PROPERTY_CHANGED,
                                   "/",
                                   true,
                                   null,
                                   new String[] { NodetypeConstant.NT_RESOURCE },
                                   false);
    } catch (RepositoryException e) {
      LOG.error("Cannot observe the documents content writes: the editors will not see a content written outside them", e);
    } finally {
      if (session != null) {
        session.logout();
      }
    }
  }

  /**
   * Closes the editor sessions a saved content write leaves stale.
   *
   * @param workspace the workspace of the events
   * @param events the property changes saved
   */
  protected void onContentWrites(String workspace, EventIterator events) {
    while (events.hasNext()) {
      Event event = events.nextEvent();
      Session session = null;
      try {
        if (event.getPath().endsWith("/" + NodetypeConstant.JCR_DATA)) {
          session = jcrService.getCurrentRepository().getSystemSession(workspace);
          Node file = session.getItem(event.getPath()).getParent().getParent();
          if (file.isNodeType(NodetypeConstant.NT_FILE) && file.isNodeType(NodetypeConstant.MIX_REFERENCEABLE)
              && isDocumentMimeSupported(file)) {
            contentUpdatedOutsideEditor(file.getUUID(), event.getUserID());
          }
        }
      } catch (RepositoryException | RuntimeException e) {
        LOG.warn("Cannot close the editor sessions left stale by a content write", e);
      } finally {
        if (session != null) {
          session.logout();
        }
      }
    }
  }

  protected boolean hasActiveConfigForDifferentKey(String docId, String key) {
    Map<String, Config> activeConfigs = cachedEditorConfigStorage.getActiveConfigsByDocId(docId);
    return activeConfigs != null
        && activeConfigs.values()
                        .stream()
                        .anyMatch(c -> c != null && !key.equals(c.getDocument().getKey()));
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public ChangeState getState(String userId, String key) throws OnlyofficeEditorException {
    Map<String, Config> configs = cachedEditorConfigStorage.getConfigsByKey(key);
    if (configs != null && !configs.isEmpty()) {
      Config config = configs.get(userId);
      if (config != null) {
        validateUser(userId, config);
        String[] users = getActiveUsers(configs);
        return new ChangeState(config.isClosed() && users.length == 0, config.getError(), users);
      } else {
        throw new BadParameterException("User editor not found " + userId);
      }
    } else {
      // not found - thus already saved
      return new ChangeState(true, null, new String[0]);
    }
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public void updateDocument(DocumentStatus status) throws OnlyofficeEditorException, RepositoryException {
    String key = status.getKey();
    Map<String, Config> configs = cachedEditorConfigStorage.getConfigsByKey(key);
    if (configs == null || configs.isEmpty()) {
      throw new BadParameterException("File key not found " + key);
    }

    Config config = resolveStatusConfig(status, configs);
    if (config == null) {
      throw new BadParameterException("User editor not found " + status.getUserId());
    }

    status.setConfig(config);
    validateUser(config.getEditorConfig().getUser().getId(), config);

    String nodePath = nodePath(config.getWorkspace(), config.getPath());

    // status of the document. Can have the following values:
    // 0 - no document with the key identifier could be found,
    // 1 - document is being edited (user opened an editor),
    // 2 - document is ready for saving (last user closed it),
    // 3 - document saving error has occurred,
    // 4 - document is closed with no changes (last user closed it)
    // 6 - document is being edited, but the current document state is saved,
    // 7 - error has occurred while force saving the document.
    long statusCode = status.getStatus();

    if (LOG.isDebugEnabled()) {
      LOG.debug(">> Onlyoffice status " + statusCode + " for " + key + ". URL: " + status.getUrl() + ". Users: "
          + Arrays.toString(status.getUsers()) + " << Local file: " + nodePath);
    }

    if (statusCode == 0) {
      // Onlyoffice doesn't know about such document. Keep a closed record for a grace period
      // instead of hard deleting immediately, so concurrent platform flows can still resolve it.
      setEditorError(config, "Error editing document: document ID not found");
      closeConfigs(key, configs);
      LOG.warn("Received Onlyoffice status: no document with the key identifier could be found. Key: " + key + ". Document: "
          + nodePath);
      throw new OnlyofficeEditorException("Error editing document: document ID not found");
    } else if (statusCode == 1) {
      // If this is a late open notification for an old key after a new active key was created,
      // keep the old config closed and do not reactivate it for docId lookup.
      if (config.isClosed() && hasActiveConfigForDifferentKey(config.getDocId(), key)) {
        LOG.warn("Ignoring late open status for superseded OnlyOffice key " + key + ". Document: " + nodePath);
      } else {
        syncUsers(configs, safeUsers(status));
      }
    } else if (statusCode == 2) {
      Editor.User lastUser = getUser(key, status.getLastUser());
      if (lastUser == null) {
        lastUser = config.getEditorConfig().getUser();
      }
      Editor.User lastModifier = getLastModifier(key);
      if (lastModifier == null) {
        lastModifier = lastUser;
      }
      // Download if OO provides a URL, or if our local timestamps indicate unsaved changes.
      boolean hasUrl = StringUtils.isNotBlank(status.getUrl());
      boolean hasUnsavedChanges = lastModifier != null && lastUser != null
          && (!lastModifier.getId().equals(lastUser.getId()) || lastUser.getLastModified() > lastUser.getLastSaved());
      if (hasUrl || hasUnsavedChanges) {
        downloadClosed(status);
      } else {
        config.closed();
        cachedEditorConfigStorage.saveConfig(List.of(key, config.getDocId()), config, false);
        broadcastEvent(status, OnlyofficeEditorService.EDITOR_CLOSED_EVENT);
      }
      closeConfigs(key, configs);
    } else if (statusCode == 3) {
      // it's an error of saving in Onlyoffice
      syncUsers(configs, safeUsers(status));
      if (activeConfigCount(configs) <= 1) {
        String url = status.getUrl();
        if (StringUtils.isNotBlank(url)) {
          // if URL available then we can download it assuming it's last successful modification
          downloadClosed(status);
          setEditorError(config, "Error in editor (" + status.getError() + "). Last change was successfully saved");
          cachedEditorConfigStorage.saveConfig(List.of(key, config.getDocId()), config, false);
          fireError(status);
          broadcastEvent(status, OnlyofficeEditorService.EDITOR_ERROR_EVENT);
          LOG.warn("Received Onlyoffice error of saving document. Key: " + key + ". Users: "
              + Arrays.toString(status.getUsers()) + ". Error: " + status.getError()
              + ". Last change was successfully saved for " + nodePath);
        } else {
          LOG.warn("Received Onlyoffice error of saving document without changes URL. Key: " + key + ". Users: "
              + Arrays.toString(status.getUsers()) + ". Document: " + nodePath + ". Error: " + status.getError());
          setEditorError(config, "Error in editor (" + status.getError() + "). No changes saved");
          cachedEditorConfigStorage.saveConfig(List.of(key, config.getDocId()), config,false);
          fireError(status);
          broadcastEvent(status, OnlyofficeEditorService.EDITOR_ERROR_EVENT);
        }
      } else {
        LOG.warn("Received Onlyoffice error of saving document with several editors. Key: " + key + ". Users: "
            + Arrays.toString(status.getUsers()) + ". Document: " + nodePath);
        setEditorError(config, "Error in editor. Document still in editing state");
        cachedEditorConfigStorage.saveConfig(List.of(key, config.getDocId()), config,false);
        fireError(status);
        broadcastEvent(status, OnlyofficeEditorService.EDITOR_ERROR_EVENT);
      }
    } else if (statusCode == 4) {
      syncUsers(configs, safeUsers(status));
      closeConfigs(key, configs);
    } else if (statusCode == 6) {
      if (LOG.isDebugEnabled()) {
        LOG.debug("Received Onlyoffice forced saved document. Key: " + key + ". Users: " + Arrays.toString(status.getUsers())
            + ". Document " + nodePath + ". URL: " + status.getUrl() + ". Download: " + status.isSaved());
      }
      if (status.saved == null || status.isSaved()) {
        LOG.debug("Document is save, and we need to download it (Node (id={}), userId={})",
                    status.getConfig().getDocId(), status.getUserId());
        downloadVersion(status);
      } else {
        saveLink(status.getUserId(), key, status.getUrl());
      }

    } else if (statusCode == 7) {
      LOG.error("Received Onlyoffice error of forced saving of document. Key: " + key + ". Users: "
          + Arrays.toString(status.getUsers()) + ". Document: " + nodePath + ". Error: " + status.getError() + ". URL: "
          + status.getUrl() + ". Download: " + status.isSaved());
    } else {
      LOG.warn("Received Onlyoffice unexpected status. Key: " + key + ". URL: " + status.getUrl() + ". Users: "
          + status.getUsers() + ". Document: " + nodePath);
    }
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public String initDocument(Node node) throws RepositoryException {
    if (node.getPrimaryNodeType().getName().equals("exo:symlink")) {
      node = (Node) finder.findItem(node.getSession(), node.getPath());
    }
    if (node.canAddMixin("mix:referenceable") && canEditDocument(node)) {
      node.addMixin("mix:referenceable");
      node.save();
    }
    return node.getUUID();
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public String initDocument(String workspace, String path) throws OnlyofficeEditorException, RepositoryException {
    Node node = node(workspace, path);
    if (node != null && isHiddenInTrash(node)) {
      // a document in the trash is answered as a path that does not exist, and is not written
      throw new PathNotFoundException("Can't find path: " + path);
    }
    return initDocument(node);
  }

  /**
   * {@inheritDoc}
   */
  public String getEditorLink(Node node, String scheme, String host, int port) throws RepositoryException,
                                                                               EditorLinkNotFoundException {
    if (canEditDocument(node)) {
      String docId = initDocument(node);
      String link = platformUrl(scheme, host, port).append(editorURLPath(docId)).toString();
      if (LOG.isDebugEnabled()) {
        LOG.debug("Editor link {}: {}", node.getPath(), link);
      }
      return link;
    } else {
      String path = node != null ? node.getPath() : null;
      if (LOG.isDebugEnabled()) {
        LOG.debug("Editor link not found for {} node", path);
      }
      throw new EditorLinkNotFoundException("Cannot get editor link for " + path + " node.");
    }
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public String getDocumentId(Node node) throws DocumentNotFoundException, RepositoryException {
    if (node.isNodeType("mix:referenceable")) {
      return node.getUUID();
    }
    throw new DocumentNotFoundException("The document not found with path: " + node.getPath());
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public Node getDocumentById(String workspace, String uuid) throws RepositoryException, DocumentNotFoundException {
    Node node = findDocumentById(workspace, uuid);
    if (isHiddenInTrash(node)) {
      // a document in the trash is answered as one that does not exist
      throw documentNotFound(workspaceOrDefault(workspace), uuid);
    }
    return node;
  }

  /**
   * Gets the document node by its id, whether it is in the trash or not.
   *
   * @param workspace the workspace, can be <code>null</code>, then a default
   *          one will be used
   * @param uuid the id of a document
   * @return the document
   * @throws DocumentNotFoundException when no document has this id
   * @throws RepositoryException the repository exception
   */
  protected Node findDocumentById(String workspace, String uuid) throws RepositoryException, DocumentNotFoundException {
    workspace = workspaceOrDefault(workspace);
    try {
      return nodeByUUID(workspace, uuid);
    } catch (ItemNotFoundException e) {
      if (LOG.isDebugEnabled()) {
        LOG.debug("The node is not found. Workspace: {}, UUID: {}", workspace, uuid);
      }
      throw documentNotFound(workspace, uuid);
    }
  }

  private String workspaceOrDefault(String workspace) throws RepositoryException {
    return workspace == null ? jcrService.getCurrentRepository().getConfiguration().getDefaultWorkspaceName() : workspace;
  }

  private DocumentNotFoundException documentNotFound(String workspace, String uuid) {
    return new DocumentNotFoundException("The document not found with uuid: " + uuid + ", and workspace: " + workspace);
  }

  /**
   * Tells whether a node is in the trash, which only the platform
   * administrators read until it is restored, and the current user is not one
   * of them. A missing identity is not an administrator, and a node that cannot
   * be tested is taken for one in the trash.
   *
   * @param node the node
   * @return true when the node is in the trash, or cannot be tested, and the
   *         current user is not a platform administrator
   */
  protected boolean isHiddenInTrash(Node node) {
    return TrashedDocumentAccess.isHiddenInTrash(trashService, node, getCurrentIdentity());
  }

  /**
   * The node of a document a user views. It is read in the user's session;
   * when that read is refused or finds the document in the trash, it is read in
   * a system session only if the document is an item of a Recycle Bin the user
   * may view it in. An anonymous visitor views no document of the trash.
   *
   * @param workspace the workspace
   * @param docId the document id
   * @param userId who views it, null for an anonymous visitor
   * @return the node, read in a system session when the user views it through
   *         a Recycle Bin
   * @throws DocumentNotFoundException when the document is in the trash and
   *           no Recycle Bin lets the user view it
   * @throws RepositoryException when the read in the user's session fails and
   *           the document is no item of a Recycle Bin
   */
  protected Node viewableNode(String workspace, String docId, String userId) throws RepositoryException, OnlyofficeEditorException {
    if (workspace == null) {
      workspace = jcrService.getCurrentRepository().getConfiguration().getDefaultWorkspaceName();
    }
    Node node;
    try {
      node = findDocumentById(workspace, docId);
    } catch (AccessDeniedException e) {
      Node binNode = binNode(workspace, docId, userId);
      if (binNode == null) {
        throw e;
      }
      return binNode;
    }
    if (TrashedDocumentAccess.isVersion(node)) {
      return viewableVersion(workspace, docId, node, userId);
    }
    if (trashService.isInTrash(node)) {
      Node binNode = binNode(workspace, docId, userId);
      if (binNode == null) {
        throw new DocumentNotFoundException("The document is in the trash. docId: " + docId + ", workspace: " + workspace);
      }
      return binNode;
    }
    return node;
  }

  /**
   * A version a user read in their session is viewed as the document it
   * versions is: given when that document is outside the trash and read by the
   * user, else only to whom a Recycle Bin of that document lets view it.
   *
   * @return the version, read in a system session when the user views it
   *         through a Recycle Bin
   * @throws DocumentNotFoundException when the document of the version is in
   *           the trash, or cannot be found or read, and no Recycle Bin lets
   *           the user view it
   */
  private Node viewableVersion(String workspace, String docId, Node version, String userId) throws RepositoryException,
                                                                                               DocumentNotFoundException {
    Node document;
    try {
      document = TrashedDocumentAccess.versionedNode(version);
    } catch (RepositoryException e) {
      document = null;
    }
    if (document != null && !trashService.isInTrash(document)) {
      return version;
    }
    Node binNode = binNode(workspace, docId, userId);
    if (binNode == null) {
      throw new DocumentNotFoundException("The document of the version is in the trash or not found. docId: " + docId
          + ", workspace: " + workspace);
    }
    return binNode;
  }

  /**
   * @return the node of a document of the trash, read in a system session,
   *         when the user may view it in a Recycle Bin; null for an anonymous
   *         visitor, who is refused before any lookup, and when the document
   *         is no item of a Recycle Bin of the trash's workspace; for the id
   *         of a version, the version, read in a system session, when the user
   *         may view the document it versions in a Recycle Bin
   * @throws DocumentNotFoundException when the user may not view it
   */
  private Node binNode(String workspace, String docId, String userId) throws RepositoryException, DocumentNotFoundException {
    Node trashHome = userId == null ? null : trashService.getTrashHomeNode();
    if (trashHome == null || !workspace.equals(trashHome.getSession().getWorkspace().getName())) {
      return null;
    }
    RecycleBinService recycleBinService = ExoContainerContext.getService(RecycleBinService.class);
    if (recycleBinService == null) {
      return null;
    }
    ExtendedSession systemSession = (ExtendedSession) trashHome.getSession();
    // A version is viewed as the document it versions is: its Recycle Bin is
    // the document's, and the version is given only while the document is in
    // the trash.
    Node version = null;
    String documentId = docId;
    try {
      Node asked = systemSession.getNodeByIdentifier(docId);
      if (TrashedDocumentAccess.isVersion(asked)) {
        version = asked;
        documentId = TrashedDocumentAccess.versionedId(asked);
      }
    } catch (ItemNotFoundException e) {
      // nothing has this id: the Recycle Bin answers below
    }
    try {
      recycleBinService.checkCanViewDocument(documentId, userId);
    } catch (ObjectNotFoundException e) {
      return null;
    } catch (IllegalAccessException e) {
      throw new DocumentNotFoundException("The document is in the trash and its Recycle Bin is not one of " + userId
          + ". docId: " + docId + ", workspace: " + workspace);
    }
    try {
      Node node = systemSession.getNodeByIdentifier(documentId);
      // A restore that ended meanwhile gives the document back to its users.
      if (!trashService.isInTrash(node)) {
        return null;
      }
      return version == null ? node : version;
    } catch (ItemNotFoundException e) {
      return null;
    }
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public List<Version> getVersions(String workspace, String docId, int itemParPage, int pageNum) throws Exception {
    List<Version> versions = new ArrayList<>();
    Node currentNode = getDocumentById(workspace, docId);
    if (itemParPage == 0) {
      return versions;
    }
    VersionNode rootVersion = new VersionNode(currentNode, currentNode.getSession());

    List<VersionNode> versionNodes = getNodeVersions(rootVersion.getChildren(), new ArrayList<>());
    int pageNbrs = (int) Math.ceil((double) versionNodes.size() / (double) itemParPage);
    for (int i = 0; i < versionNodes.size(); i++) {
      VersionNode versionNode = versionNodes.get(i);
      Version version = new Version();
      version.setAuthor(versionNode.getAuthor());
      version.setName(versionNode.getName());
      version.setDisplayName(versionNode.getDisplayName());
      String displayName = versionNode.getAuthor();
      User versionAuthor = getUser(versionNode.getAuthor());
      if (versionAuthor != null) {
        displayName = versionAuthor.getDisplayName();
      }
      version.setFullName(displayName);
      version.setVersionLabels(versionNode.getVersionLabels());
      version.setCreatedTime(versionNode.getCreatedTime().getTimeInMillis());
      version.setVersionPageNumber(pageNbrs);
      versions.add(version);
    }
    return getPages(versions, itemParPage, pageNum);
  }

  private String extractSpacePrettyName(String path) {
    if (path == null) {
      return null;
    }
    String[] parts = path.split("/");

    if (parts.length > 3 && "Groups".equals(parts[1]) && "spaces".equals(parts[2])) {
      return parts[3];
    }
    return null;
  }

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
  @Override
  public boolean canAccessDocumentLocation(Node node, String userId) throws RepositoryException {
    if (userId == null) {
      // An anonymous visitor (public site viewer) has no drive or space to browse
      return false;
    }
    if (node.isNodeType(NodetypeConstant.NT_FROZEN_NODE)) {
      // a version is under the version storage: the location is the one of its document
      try {
        node = node.getSession().getNodeByUUID(node.getProperty(JCR_FROZEN_UUID).getString());
      } catch (ItemNotFoundException | AccessDeniedException _) {
        return false;
      }
    }
    String path = node.getPath();
    if (path.startsWith(usersPath)) {
      return userId.equals(getUserId(path));
    }
    if (path.startsWith(groupsPath)) {
      String spaceName = extractSpacePrettyName(path);
      if (spaceName == null) {
        String groupId = extractGroupDriveId(path);
        return groupId != null && isGroupMember(userId, groupId);
      }
      Space space = spaceService.getSpaceByPrettyName(spaceName);
      if (space == null) {
        space = spaceService.getSpaceByGroupId("/spaces/" + spaceName);
      }
      return space != null && spaceService.isMember(space, userId);
    }
    return false;
  }

  /**
   * Gives the id of the group whose drive holds the path: a group drive is the
   * {@code Documents} folder of the group's node under the groups root. The
   * drive is the one of the first {@code Documents} folder, so that a folder of
   * that drive named {@code Documents} keeps the drive's group.
   *
   * @param path the path of a node under the groups root
   * @return the group id, or null when the path is not in a group drive
   */
  private String extractGroupDriveId(String path) {
    String[] parts = path.substring(groupsPath.length()).split("/");
    for (int i = 2; i < parts.length; i++) {
      if ("Documents".equals(parts[i])) {
        return "/" + String.join("/", Arrays.copyOfRange(parts, 1, i));
      }
    }
    return null;
  }

  private boolean isGroupMember(String userId, String groupId) {
    try {
      return !organization.getMembershipHandler().findMembershipsByUserAndGroup(userId, groupId).isEmpty();
    } catch (Exception e) {
      LOG.warn("Cannot read the memberships of user {} in group {}", userId, groupId, e);
      return false;
    }
  }

  /**
   * Tells whether the document is shared with the user by name: a share from
   * Documents gives the user a permission entry of their own on the document,
   * with a link to it in their Shared folder.
   *
   * @param node the document node, or one of its versions
   * @param userId the user name, null for a visitor without an account
   * @return true when the document carries a permission entry for the user
   * @throws RepositoryException when the permissions cannot be read
   */
  private boolean isSharedWithUser(Node node, String userId) throws RepositoryException {
    if (userId == null) {
      return false;
    }
    if (node.isNodeType(NodetypeConstant.NT_FROZEN_NODE)) {
      try {
        node = node.getSession().getNodeByUUID(node.getProperty(JCR_FROZEN_UUID).getString());
      } catch (ItemNotFoundException | AccessDeniedException _) {
        return false;
      }
    }
    return node instanceof ExtendedNode extendedNode && !extendedNode.getACL().getPermissions(userId).isEmpty();
  }

  private <T> List<T> getPages(List<T> c, Integer pageSize, int nb) {
    if (c == null || c.isEmpty())
      return Collections.emptyList();
    List<T> list = new ArrayList<T>(c);
    if (pageSize == null || pageSize <= 0 || pageSize > list.size())
      pageSize = list.size();
    int numPages = (int) Math.ceil((double) list.size() / (double) pageSize);
    List<List<T>> pages = new ArrayList<List<T>>(numPages);
    for (int pageNum = 0; pageNum < numPages;)
      pages.add(list.subList(pageNum * pageSize, Math.min(++pageNum * pageSize, list.size())));
    return pages.get(nb);
  }

  private List<VersionNode> getNodeVersions(List<VersionNode> children, List<VersionNode> versionNodes) throws Exception {
    for (int i = 0; i < children.size(); i++) {
      versionNodes.add(children.get(i));
      List<VersionNode> child = children.get(i).getChildren();
      if (!child.isEmpty()) {
        getNodeVersions(child, versionNodes);
      }
    }
    versionNodes.sort((v1, v2) -> {
      try {
        if (Integer.parseInt(v1.getName()) < Integer.parseInt(v2.getName())) {
          return 1;
        } else {
          return 0;
        }
      } catch (Exception e) {
        return 0;
      }
    });
    return versionNodes;
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public Node getDocument(String workspace, String path) throws RepositoryException, BadParameterException {
    if (workspace == null) {
      workspace = jcrService.getCurrentRepository().getConfiguration().getDefaultWorkspaceName();
    }
    try {
      Node node = node(workspace, path);
      if (node != null && isHiddenInTrash(node)) {
        // the finder follows a shortcut to its document, which may be in the trash: answered as nothing found
        return null;
      }
      return node;
    } catch (ItemNotFoundException e) {
      if (LOG.isDebugEnabled()) {
        LOG.debug("The node is not found. Workspace: {}, path: {}", workspace, path);
      }
      return null;
    }
  }

  /**
   * On-start initializer.
   */
  @Override
  public void start() {
    if (isCluster() && StringUtils.isBlank(System.getProperty(DOCBUILDER_NODE_URL_PROPERTY))) {
      LOG.warn("Property '{}' is not set: in a cluster, the Document Builder runs fail until each node sets it to a URL "
          + "the Document Server reaches that node at", DOCBUILDER_NODE_URL_PROPERTY);
    }
    InputStream is = null;
    Session session = null;
    String nodetypeConfigurationFile = "/conf/portal/jcr/onlyoffice-nodetypes.xml";
    try (DigestInputStream ds= new DigestInputStream(OnlyofficeEditorService.class.getResourceAsStream(nodetypeConfigurationFile), MessageDigest.getInstance("MD5"))) {
      String workspace = jcrService.getCurrentRepository().getConfiguration().getDefaultWorkspaceName();
      session = jcrService.getCurrentRepository().getSystemSession(workspace);
      ExtendedNodeTypeManager nodeTypeManager = (ExtendedNodeTypeManager) session.getWorkspace().getNodeTypeManager();

      byte[] buffer = new byte[4096];
      while (ds.read(buffer) != -1) {
        // Read file to compute MD5 checksum
      }
      String md5sum = HexUtils.toHexString(ds.getMessageDigest().digest());
      SettingService settingService = CommonsUtils.getService(SettingService.class);
      SettingValue<?> settingValue = settingService.get(Context.GLOBAL,
                                                        Scope.APPLICATION.id("OnlyOffice"),
                                                        "nodetype-configuration-md5");
      if (settingValue == null || !md5sum.equals(settingValue.getValue())) {
        LOG.debug("Nodetype configuration MD5 checksum has changed: {} != {}, update nodetypes.", md5sum, settingValue != null ? settingValue.getValue() : "null");
        //nodetype configuration has changed, we need to update it
        is = OnlyofficeEditorService.class.getResourceAsStream(nodetypeConfigurationFile);
        nodeTypeManager.registerNodeTypes(is, ExtendedNodeTypeManager.REPLACE_IF_EXISTS, NodeTypeDataManager.TEXT_XML);
        // Update the setting value with the new MD5 checksum
        settingService.set(Context.GLOBAL, Scope.APPLICATION.id("OnlyOffice"), "nodetype-configuration-md5", new SettingValue<>(md5sum));
      } else {
        LOG.debug("Nodetype configuration MD5 checksum is the same: {}, nodetypes are not updated.", md5sum);
      }
    } catch (Exception e) {
      LOG.error("Cannot update nodetypes.", e);
    } finally {
      if(session != null) {
        session.logout();
      }
      if (is != null) {
        try {
          is.close();
        } catch (IOException e) {
          LOG.error("Cannot close InputStream", e);
        }
      }
    }
    observeContentWrites();
    LOG.info("Onlyoffice Editor service successfuly started");
  }

  /**
   * On-stop finalizer.
   */
  @Override
  public void stop() {
    LOG.info("Onlyoffice  Editor service successfuly stopped");
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public void addTypePlugin(ComponentPlugin plugin) {
    Class<DocumentTypePlugin> pclass = DocumentTypePlugin.class;
    if (pclass.isAssignableFrom(plugin.getClass())) {
      DocumentTypePlugin newPlugin = pclass.cast(plugin);
      if (this.documentTypePlugin != null) {
        LOG.info("Replace existing DocumentTypePlugin {} with new one {}",
                 this.documentTypePlugin.getMimeTypes().stream().collect(Collectors.joining(",")),
                 newPlugin.getMimeTypes().stream().collect(Collectors.joining(",")));
      } else {
        LOG.info("Use DocumentTypePlugin {}", newPlugin.getMimeTypes().stream().collect(Collectors.joining(",")));
      }
      this.documentTypePlugin = newPlugin;
      if (LOG.isDebugEnabled()) {
        LOG.debug("Set documentTypePlugin instance of {}", plugin.getClass().getName());
      }
    } else {
      LOG.error("The documentTypePlugin plugin is not an instance of " + pclass.getName());
    }
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public boolean canEditDocument(Node node) throws RepositoryException {
    boolean res = false;
    if (node != null) {
      if (isDocumentMimeSupported(node)) {
        String remoteUser = WCMCoreUtils.getRemoteUser();
        String superUser = WCMCoreUtils.getSuperUser();
        boolean locked = node.isLocked();
        if (locked && (remoteUser.equalsIgnoreCase(superUser) || node.getLock().getLockOwner().equals(remoteUser))) {
          locked = false;
        }
        res = !locked && PermissionUtil.canSetProperty(node);
      }
    }
    if (!res && LOG.isDebugEnabled()) {
      LOG.debug("Cannot edit: {}", node != null ? node.getPath() : null);
    }
    return res;
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public boolean isDocumentMimeSupported(Node node) throws RepositoryException {
    if (this.documentTypePlugin != null) {
      if (node != null) {
        String mimeType;
        if (node.isNodeType(Utils.NT_FILE)) {
          mimeType = node.getNode(Utils.JCR_CONTENT).getProperty(Utils.JCR_MIMETYPE).getString();
        } else {
          mimeType = new MimeTypeResolver().getMimeType(node.getName());
        }
        return this.documentTypePlugin.getMimeTypes().contains(mimeType);
      } else {
        return false;
      }
    }
    return true;
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public void downloadVersion(String userId,
                              String key,
                              boolean coEdited,
                              boolean forcesaved,
                              String comment,
                              String contentUrl) {
    String docId = null;
    Config config = null;
    try {
      config = getEditorByKey(userId, key);
      if (config == null) {
        LOG.warn("Cannot download OnlyOffice version: config not found. userId: " + userId + ", key: " + key);
        return;
      }
      docId = config.getDocId();
    } catch (RepositoryException | OnlyofficeEditorException e) {
      LOG.error("Cannot obtain config. docId: " + docId, e);
      return;
    }
    DocumentStatus status = new DocumentStatus.Builder().config(config)
                                                        .key(key)
                                                        .url(contentUrl)
                                                        .comment(comment)
                                                        .userId(userId)
                                                        .coEdited(coEdited)
                                                        .forcesaved(forcesaved)
                                                        .build();
    downloadVersion(status);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public Editor.User getLastModifier(String key) {
    Map<String, Config> configs = cachedEditorConfigStorage.getConfigsByKey(key);
    Editor.User lastUser = null;
    if (configs != null && !configs.isEmpty()) {
      long maxLastModified = 0;
      for (Entry<String, Config> entry : configs.entrySet()) {
        Editor.User user = entry.getValue().getEditorConfig().getUser();
        long lastModified = user.getLastModified();
        if (lastModified > maxLastModified) {
          maxLastModified = lastModified;
          lastUser = user;
        }
      }
    }
    return lastUser;
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public void setLastModifier(String key, String userId) {
    Map<String, Config> configs = cachedEditorConfigStorage.getConfigsByKey(key);
    if (configs != null && !configs.isEmpty()) {
      Config config = configs.get(userId);
      config.getEditorConfig().getUser().setLastModified(System.currentTimeMillis());
      cachedEditorConfigStorage.saveConfig(List.of(key,config.getDocId()),config,false);
    }
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public Editor.User getUser(String key, String userId) {
    Map<String, Config> configs = cachedEditorConfigStorage.getConfigsByKey(key);
    if (configs != null && configs.containsKey(userId)) {
      return configs.get(userId).getEditorConfig().getUser();
    }
    return null;
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public void forceSave(String userId, String key, boolean download, boolean coEdit, boolean forcesaved, String comment) {
    HttpURLConnection connection = null;
    try {
      Userdata userdata = new Userdata(userId, download, coEdit, forcesaved, comment);
      String json = new JSONObject().put("c", "forcesave").put("key", key).put("userdata", userdata.toJSON()).toString();
      byte[] postDataBytes = json.toString().getBytes("UTF-8");

      URL url = new URL(commandServiceUrl);
      connection = (HttpURLConnection) url.openConnection();
      connection.setRequestMethod("POST");
      connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
      connection.setRequestProperty("Content-Length", String.valueOf(postDataBytes.length));
      connection.setDoOutput(true);
      connection.setDoInput(true);

      Map<String, Object> claims = new LinkedHashMap<>();
      claims.put("sub", "exo-onlyoffice");
      claims.put("c", "forcesave");
      claims.put("key", key);
      claims.put("userdata", userdata.toJSON());
      connection.setRequestProperty(AUTHORIZATION_HEADER,
                                    BEARER_PREFIX + documentServerTokens.sign(claims, DocumentServerOperation.COMMAND));

      try (OutputStream outputStream = connection.getOutputStream()) {
        outputStream.write(postDataBytes);
      } catch (Exception e) {
        LOG.error("Error occured while sending request to Document Server: ", e);
      }
      // read the response
      InputStream in = new BufferedInputStream(connection.getInputStream());
      String response = IOUtils.toString(in, "UTF-8");
      if (LOG.isDebugEnabled()) {
        LOG.debug("Command service responded on forcesave command: " + response);
      }
    } catch (Exception e) {
      LOG.error("Error in sending forcesave command. UserId: " + userId + ". Key: " + key + ". Download: " + download, e);
    } finally {
      if (connection != null) {
        connection.disconnect();
      }
    }
  }

  /**
   * {@inheritDoc}
   */
  @Override
  @Deprecated(forRemoval = true)
  public boolean validateToken(String token, String key) {
    return validateToken(token, key, DocumentServerOperation.DOWNLOAD);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public boolean validateToken(String token, String key, DocumentServerOperation operation) {
    return documentServerTokens.validate(token, key, operation);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public boolean validateDownloadToken(String token, String userId, String key) {
    return documentServerTokens.validateDownload(token, userId, key);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public boolean validateCallback(String token, String key, String body) {
    return documentServerTokens.validateCallback(token, key, body);
  }

  @Override
  public void updateTitle(String workspace, String docId, String newTitle, String userId) {
    ConversationState contextState = ConversationState.getCurrent();
    SessionProvider contextProvider = sessionProviders.getSessionProvider(null);
    if (!setUserConvoState(userId)) {
      LOG.error("Cannot set user conversation state: {}", userId);
      return;
    }
    try {
      newTitle = Text.escapeIllegalJcrChars(newTitle);
      // Check and escape newTitle
      if (StringUtils.isBlank(newTitle)) {
        LOG.warn("Cannot rename document docId: " + docId + " - new title is empty");
        return;
      }
      NodeImpl node = (NodeImpl) getDocumentById(workspace, docId);
      if (!canRenameDocument(node)) {
        LOG.debug("User {} is not allowed to rename document docId: {}", userId, docId);
        return;
      }
      Node parentNode = node.getParent();
      if (parentNode.canAddMixin(NodetypeConstant.MIX_REFERENCEABLE)) {
        parentNode.addMixin(NodetypeConstant.MIX_REFERENCEABLE);
        parentNode.save();
      }

      String destPath =
                      parentNode.getPath().equals("/") ? parentNode.getPath() + newTitle : parentNode.getPath() + "/" + newTitle;
      parentNode.getSession().move(node.getPath(), destPath);
      node.setProperty("exo:lastModifier", userId);
      node.setProperty("exo:name", newTitle);
      node.setProperty("exo:title", newTitle);
      node.refresh(true);
      parentNode.getSession().save();

    } catch (Exception e) {
      if (LOG.isDebugEnabled()) {
        LOG.debug("Rename is not successful!", e);
      }
    } finally {
      restoreConvoState(contextState, contextProvider);
    }
  }

  /**
   * Gets the user.
   *
   * @param username the username
   * @return the user
   * @throws OnlyofficeEditorException the onlyoffice editor exception
   */
  @Override
  public User getUser(String username) throws OnlyofficeEditorException {
    try {
      return organization.getUserHandler().findUserByName(username);
    } catch (Exception e) {
      throw new OnlyofficeEditorException("Error searching user " + username, e);
    }
  }

  /**
   * Addds file preferences to the node (path for opening shared doc for particular user).
   * @param node the node
   * @param userId the userId
   * @param path the path
   * @throws RepositoryException  the repositoryException
   */
  @Override
  public void addFilePreferences(Node node, String userId, String path) throws RepositoryException {
    Node preferences;
    if (!node.hasNode("eoo:preferences")) {
      if (node.canAddMixin("eoo:onlyofficeFile")) {
        node.addMixin("eoo:onlyofficeFile");
      }
      preferences = node.addNode("eoo:preferences");
    } else {
      preferences = node.getNode("eoo:preferences");
    }

    Node userPreferences;
    if (!preferences.hasNode(userId)) {
      userPreferences = preferences.addNode(userId, "eoo:userPreferences");
    } else {
      userPreferences = preferences.getNode(userId);
    }
    userPreferences.setProperty("path", path);
    node.save();
  }

  @Override
  public String getDocumentServiceSecret() {
    return documentserverSecret;
  }

  @Override
  public boolean isDocumentCoedited(String key) {
    Map<String, Config> configs = cachedEditorConfigStorage.getConfigsByKey(key);
    return configs != null && !configs.isEmpty() && configs.size() > 1;
  }

  /**
   * Save link.
   *
   * @param userId the userId
   * @param key the key
   * @param url the url
   */
  protected void saveLink(String userId, String key, String url) {
    Map<String, Config> configs = cachedEditorConfigStorage.getConfigsByKey(key);
    if (configs != null && !configs.isEmpty()) {
      Config config = configs.get(userId);
      config.getEditorConfig().getUser().setDownloadLink(url);
      config.getEditorConfig().getUser().setLinkSaved(System.currentTimeMillis());
      cachedEditorConfigStorage.saveConfig(List.of(key,config.getDocId()), config, false);
    }
  }

  /**
   * Downloads document's content to the JCR node when the editor is closed.
   * 
   * @param status the status
   */
  protected void downloadClosed(DocumentStatus status) {
    Config config = status.getConfig();
    // First mark closing, then do actual download and save in storage
    config.closing();
    broadcastEvent(status, OnlyofficeEditorService.EDITOR_CLOSED_EVENT);
    try {
      if(LOG.isDebugEnabled()) {
        LOG.debug("Document is closed, download it (Node (id={}), userId={})",
                  status.getConfig().getDocId(), status.getUserId());
      }
      download(status);
      config.getEditorConfig().getUser().setLastSaved(System.currentTimeMillis());
      config.closed(); // reset transient closing state
      cachedEditorConfigStorage.saveConfig(List.of(config.getDocument().getKey(), config.getDocId()), config, false);
    } catch (OnlyofficeEditorException | RepositoryException e) {
      LOG.error("Error occured while downloading document content [Closed]. docId: " + config.getDocId(), e);
    }
  }

  /**
   * Node title.
   *
   * @param node the node
   * @return the string
   * @throws RepositoryException the repository exception
   */
  protected String nodeTitle(Node node) throws RepositoryException {
    String title = null;
    if (node.hasProperty("exo:title")) {
      title = node.getProperty("exo:title").getString();
    } else if (node.hasProperty("jcr:content/dc:title")) {
      Property dcTitle = node.getProperty("jcr:content/dc:title");
      if (dcTitle.getDefinition().isMultiple()) {
        Value[] dctValues = dcTitle.getValues();
        if (dctValues.length > 0) {
          title = dctValues[0].getString();
        }
      } else {
        title = dcTitle.getString();
      }
    } else if (node.hasProperty("exo:name")) {
      // FYI exo:name seems the same as node name
      title = node.getProperty("exo:name").getString();
    }
    if (title == null) {
      try {
        title = URLDecoder.decode(node.getName(), UTF_8);
      } catch (UnsupportedEncodingException e) {
        LOG.warn("Cannot decode node name using URLDecoder. {}", e.getMessage());
      }
    }
    return title;
  }

  /**
   * File type.
   *
   * @param node the node
   * @return the string
   * @throws RepositoryException the repository exception
   */
  protected String fileType(Node node) throws RepositoryException{
    String title = nodeTitle(node);
    int dotIndex = title.lastIndexOf('.');
    if (dotIndex >= 0 && dotIndex < title.length()) {
      String fileExt = title.substring(dotIndex + 1).trim().toLowerCase();
      if (fileTypes.containsKey(fileExt)) {
        return fileExt;
      }
    } else {
      try {
        String mimeType = getMimeType(node);
        if (StringUtils.isNotBlank(mimeType)) {
          return DMSMimeTypeResolver.getInstance().getExtension(mimeType);
        }
      } catch (Exception e) {
        LOG.debug("Could not instantiate DMSMimeTypeResolver ");
        return null;
      }
    }
    return null;
  }

  /**
   * Document type.
   *
   * @param fileType the file type
   * @return the string
   */
  protected String documentType(String fileType) {
    if(StringUtils.isNotBlank(fileType)) {
      String docType = fileTypes.get(fileType);
      if (docType != null) {
        return docType;
      }
    }
    return TYPE_TEXT; // we assume text document by default
  }

  /**
   * Get the MimeType
   *
   * @param node the node
   * @return the MimeType
   */
  public static String getMimeType(Node node) {
    try {
      if (node.getPrimaryNodeType().getName().equals(NodetypeConstant.NT_FILE)) {
        if (node.hasNode(NodetypeConstant.JCR_CONTENT))
          return node.getNode(NodetypeConstant.JCR_CONTENT)
                  .getProperty(NodetypeConstant.JCR_MIME_TYPE)
                  .getString();
      }
    } catch (RepositoryException e) {
      if (LOG.isDebugEnabled()) {
        LOG.warn("Error while retrieving the mimetype of node {}. Return empty mimetype. Error: {}", node, e.getMessage());
      } else {
        LOG.warn("Error while retrieving the mimetype of node {}. Return empty mimetype.", node, e);
      }
    }
    return "";
  }
  /**
   * Node content.
   *
   * @param node the node
   * @return the node
   * @throws RepositoryException the repository exception
   */
  protected Node nodeContent(Node node) throws RepositoryException {
    return node.getNode(NodetypeConstant.JCR_CONTENT);
  }

  /**
   * Node created.
   *
   * @param node the node
   * @return the calendar
   * @throws RepositoryException the repository exception
   */
  protected Calendar nodeCreated(Node node) throws RepositoryException {
    return node.getProperty("jcr:created").getDate();
  }

  /**
   * Mime type.
   *
   * @param content the content
   * @return the string
   * @throws RepositoryException the repository exception
   */
  protected String mimeType(Node content) throws RepositoryException {
    return content.getProperty("jcr:mimeType").getString();
  }

  /**
   * Data.
   *
   * @param content the content
   * @return the property
   * @throws RepositoryException the repository exception
   */
  protected Property data(Node content) throws RepositoryException {
    return content.getProperty(NodetypeConstant.JCR_DATA);
  }

  /**
   * Generate id.
   *
   * @param workspace the workspace
   * @param path the path
   * @return the uuid
   */
  protected UUID generateId(String workspace, String path) {
    StringBuilder s = new StringBuilder();
    s.append(workspace);
    s.append(path);
    s.append(System.currentTimeMillis());
    s.append(String.valueOf(RANDOM.nextLong()));

    return UUID.nameUUIDFromBytes(s.toString().getBytes());
  }

  /**
   * Node path with the pattern workspace:path/to/node.
   *
   * @param workspace the workspace
   * @param path the path
   * @return the string
   */
  protected String nodePath(String workspace, String path) {
    return new StringBuilder().append(workspace).append(":").append(path).toString();
  }

  /**
   * Node path with the pattern workspace:path/to/node.
   *
   * @param config the config
   * @return the string
   */
  protected String nodePath(Config config) {
    return nodePath(config.getWorkspace(), config.getPath());
  }

  /**
   * Sync users.
   *
   * @param configs the configs
   * @param users the users
   * @return true, if actually changed editor config user(s)
   */
  protected boolean syncUsers(Map<String, Config> configs, String[] users) {
    Set<String> editors = new HashSet<String>(Arrays.asList(users));
    // remove gone editors
    boolean updated = false;
    for (Iterator<Map.Entry<String, Config>> ceiter = configs.entrySet().iterator(); ceiter.hasNext();) {
      Map.Entry<String, Config> ce = ceiter.next();
      String user = ce.getKey();
      Config config = ce.getValue();

      DocumentStatus status = new DocumentStatus.Builder().config(config)
                                                          .key(config.getDocument().getKey())
                                                          .url(config.getEditorUrl())
                                                          .users(users)
                                                          .build();

      if (editors.contains(user)) {
        if ((config.isCreated() || config.isClosed()) && !isClosedByOutsideWrite(config)) {
          // editor was (re)opened by user
          config.open();
          // opened in the storage only if no content write closed it since this
          // copy was read: a callback read before the write would reopen the key
          if (cachedEditorConfigStorage.reopenConfig(config)) {
            fireJoined(status);
            broadcastEvent(status, OnlyofficeEditorService.EDITOR_OPENED_EVENT);
            updated = true;
          } else {
            config.setError(CONTENT_UPDATED_OUTSIDE_EDITOR);
            config.closed();
          }
        }
      } else {
        // editor was closed by user: it will be closing if closed via WebUI of
        // ECMS explorer, open in general case
        if (config.isClosing() || config.isOpen()) {
          // closed because user sync happens when someone else still editing or
          // nothing edited
          config.closed();
          fireLeaved(status);
          broadcastEvent(status, OnlyofficeEditorService.EDITOR_CLOSED_EVENT);
          updated = true;
          updateCache(config);
        }
      }
    }
    return updated;
  }

  /**
   * Gets the current users.
   *
   * @param configs the configs
   * @return the current users
   */
  protected String[] getActiveUsers(Map<String, Config> configs) {
    // copy key set to avoid confuses w/ concurrency
    Set<String> userIds = new LinkedHashSet<String>(configs.keySet());
    // remove not existing locally (just removed), not yet open (created) or
    // already closed
    for (Iterator<String> uiter = userIds.iterator(); uiter.hasNext();) {
      String userId = uiter.next();
      Config config = configs.get(userId);
      if (config == null || config.isCreated() || config.isClosed()) {
        uiter.remove();
      }
    }
    return userIds.toArray(new String[userIds.size()]);
  }

  /**
   * Downloads document's content to the JCR node creating a new version.
   * 
   * @param status the status
   */
  protected void downloadVersion(DocumentStatus status) {
    try {
      download(status);
      Config config = status.getConfig();
      config.getEditorConfig().getUser().setLastSaved(System.currentTimeMillis());
      updateCache(config);
    } catch (RepositoryException | OnlyofficeEditorException e) {
      Config config = status.getConfig();
      LOG.error("Error occured while downloading document [Version]. docId: " + (config != null ? config.getDocId() : null), e);
    }
  }

  /**
   * Downloads document's content to the JCR node.
   * 
   * @param status the status
   * @throws OnlyofficeEditorException the OnlyofficeEditorException
   * @throws RepositoryException the RepositoryException
   */
  protected void download(DocumentStatus status) throws OnlyofficeEditorException, RepositoryException {
    Config config = status.getConfig();
    String workspace = config.getWorkspace();
    String path = config.getPath();

    if (LOG.isDebugEnabled()) {
      LOG.debug("User {} start a download for document path={}, documentId={}, documentKey={}, documentStatus={}",
                status.getUserId(),
                path,
                config.getDocId(),
                config.getDocument().getKey(),
                status);
    }

    String userId = status.getUserId();
    validateUser(userId, config);
    String contentUrl = status.getUrl();
    Calendar editedTime = Calendar.getInstance();
    HttpURLConnection connection = null;
    InputStream data = null;
    // If we have content to download
    if (contentUrl != null) {
      try {
        URL url = new URL(contentUrl);
        if (LOG.isDebugEnabled()) {
          LOG.debug("Download start on url={}, (userId={}, documentId={}, documentKey={})",
                    contentUrl,
                    userId,
                    config.getDocId(),
                    config.getDocument().getKey());
        }
        connection = (HttpURLConnection) url.openConnection();
        data = connection.getInputStream();
        if (data == null) {
          logError(userId, config.getPath(), config.getDocId(), config.getDocument().getKey(), "Content stream is null");
          throw new OnlyofficeEditorException("Content stream is null");
        }
        if (LOG.isDebugEnabled()) {
          LOG.debug("Download ends on url={}. Downloaded size={} (userId={}, documentId={}, documentKey={})",
                    contentUrl,
                    data.available(),
                    userId,
                    config.getDocId(),
                    config.getDocument().getKey());
        }
      } catch (MalformedURLException e) {
        logError(userId, config.getPath(), config.getDocId(), config.getDocument().getKey(), "Error parsing content URL");
        throw new OnlyofficeEditorException("Error parsing content URL " + contentUrl + " for " + path, e);
      } catch (IOException e) {
        logError(userId, config.getPath(), config.getDocId(), config.getDocument().getKey(), "Error reading content stream");
        throw new OnlyofficeEditorException("Error reading content stream " + contentUrl + " for " + path, e);
      }
    }

    if (data == null && isSupersededKey(config)) {
      // a superseded session's save with no content has nothing to keep: the
      // head, its author and its sessions stay as the content write left them
      LOG.info("Skipped the save with no content of a superseded session of document {} by {}", config.getDocId(), userId);
      return;
    }
    // remember real context state and session provider to restore them at the end
    ConversationState contextState = ConversationState.getCurrent();
    SessionProvider contextProvider = sessionProviders.getSessionProvider(null);
    String previousWriteKey = EDITOR_WRITE_KEY.get();
    boolean superseded = data != null && isSupersededKey(config);
    EDITOR_WRITE_KEY.set(config.getDocument().getKey());
    try {
      // We want do all the job under actual (last editor) user here
      // Notable that some WCM actions (FileUpdateActivityListener) will fail if
      // user will be anonymous.
      // TODO Consider from a security point: will it be possible to hack to
      // make a download under another user?
      if (!setUserConvoState(userId)) {
        logError(userId, config.getPath(), config.getDocId(), config.getDocument().getKey(), "Cannot set conversation state");
        throw new OnlyofficeEditorException("Cannot set conversation state " + userId);
      }

      if (LOG.isDebugEnabled()) {
        LOG.debug("Create new version if needed for document path={}, documentId={}, documentKey={}, userId={}",
                  path,
                  config.getDocId(),
                  config.getDocument().getKey(), userId);
      }
      // work in user session
      Node node = null;
      DocumentNotFoundException notFoundEx = null;
      try {
        node = findDocumentById(workspace, config.getDocId());
        if (trashService.isInTrash(node)) {
          notFoundEx = new DocumentNotFoundException("The document is in trash. docId: " + config.getDocId() + ", workspace: "
              + workspace);
          throw notFoundEx;
        }
      } catch (AccessDeniedException e) {
        DocumentStatus errorStatus = new DocumentStatus.Builder().config(config)
                                                                 .error(OnlyofficeEditorListener.FILE_DELETED_ERROR)
                                                                 .build();
        fireError(errorStatus);

        logError(userId, config.getPath(), config.getDocId(), config.getDocument().getKey(), "Access denied");
        notFoundEx = new DocumentNotFoundException("Access denied. docId: " + config.getDocId() + ", workspace: " + workspace);
      } catch (DocumentNotFoundException e) {
        DocumentStatus errorStatus = new DocumentStatus.Builder().config(config)
                                                                 .error(OnlyofficeEditorListener.FILE_DELETED_ERROR)
                                                                 .build();
        fireError(errorStatus);
        logError(userId, config.getPath(), config.getDocId(), config.getDocument().getKey(), "The document is not found.");
      }
      if (notFoundEx != null) {
        throw notFoundEx;
      }

      Node content = nodeContent(node);
      String nodePath = nodePath(workspace, node.getPath());
      // lock node first, this also will check if node isn't locked by another
      // user (will throw exception)

      if (LOG.isDebugEnabled()) {
        LOG.debug("Node with id={} founded. Node path={}, userId={}",
                  node.getUUID(),
                  node.getPath(),
                  userId);
      }

      final LockState lock = lock(node, config);
      if(LOG.isDebugEnabled()) {
        LOG.debug("Lock function return, lock={} (Node (id={},path={}), userId={})",
                  lock ,node.getUUID(), node.getPath(), userId);
      }
      if (lock.canEdit()) {
        if(LOG.isDebugEnabled()) {
          LOG.debug("Lock allow edit (Node (id={},path={}), userId={})",
                    node.getUUID(), node.getPath(), userId);
        }
        // This modifierConfig can be different from 'config'
        Path supersededHead = null;
        boolean supersededContentSaved = false;
        Config modifierConfig = getEditor(userId, config.getDocId(), false);
        if (modifierConfig == null) {
          modifierConfig = config;
        }

        try {
          if (node.canAddMixin("eoo:onlyofficeFile")) {
            node.addMixin("eoo:onlyofficeFile");
            if(LOG.isDebugEnabled()) {
              LOG.debug("Mixin eeo:onlyofficeFile added (Node (id={},path={}), userId={})",
                        node.getUUID(), node.getPath(), userId);
            }
          }
          boolean versionable = node.isNodeType("mix:versionable");
          // the head's author and date, which the written-back head keeps
          String headModifier = null;
          Calendar headModified = null;
          if (superseded && versionable) {
            headModifier = node.hasProperty("exo:lastModifier") ? node.getProperty("exo:lastModifier").getString() : null;
            headModified = node.hasProperty(EXO_LAST_MODIFIED_DATE) ? node.getProperty(EXO_LAST_MODIFIED_DATE).getDate() : null;
          }

          if(LOG.isDebugEnabled()) {
            LOG.debug("Node is versionable={} (Node (id={},path={}), userId={})",
                      versionable, node.getUUID(), node.getPath(), userId);
          }
          // Used in DocumentUpdateActivityListener
          boolean sameModifier = false;
          Calendar contentCreated = content.getProperty("exo:dateCreated").getDate();
          Calendar contentModified = content.getProperty("exo:dateModified").getDate();
          if (node.hasProperty("exo:lastModifier") && !contentCreated.equals(contentModified)) {
            sameModifier = userId.equals(node.getProperty("exo:lastModifier").getString());
            node.setProperty("exo:lastModifier", userId);
            if(LOG.isDebugEnabled()) {
              LOG.debug("Last modifier updated : sameModifier={}, lastModifier={} (Node (id={},path={}), userId={})",
                        sameModifier, userId,node.getUUID(), node.getPath(), userId);
            }
          }

          // TODO: Need to set SameModifier to false if last time the document was saved by forcesave
          modifierConfig.setSameModifier(sameModifier);
          modifierConfig.setPreviousModified(content.getProperty("jcr:lastModified").getDate());

          content.setProperty("jcr:lastModified", editedTime);
          if (content.hasProperty("exo:dateModified")) {
            content.setProperty("exo:dateModified", editedTime);
          }
          if (content.hasProperty(EXO_LAST_MODIFIED_DATE)) {
            content.setProperty(EXO_LAST_MODIFIED_DATE, editedTime);
          }
          if (node.hasProperty(EXO_LAST_MODIFIED_DATE)) {
            node.setProperty(EXO_LAST_MODIFIED_DATE, editedTime);
          }

          if (node.hasProperty("exo:dateModified")) {
            node.setProperty("exo:dateModified", editedTime);
          }
          if(LOG.isDebugEnabled()) {
            LOG.debug("Property lastModified updated={} (Node (id={},path={}), userId={})",
                      editedTime,node.getUUID(), node.getPath(), userId);
          }

          // Add comment to the FileActivity
          String versionSummary = null;
          if (status.getComment() != null && !status.getComment().trim().isEmpty()) {
            versionSummary = status.getComment().trim();
          }
            node.setProperty("eoo:commentId", "");
            config.getEditorPage().setComment(null);
          if(LOG.isDebugEnabled()) {
            LOG.debug("Update config={} (Node (id={},path={}), userId={})",
                      config.toString(),node.getUUID(), node.getPath(), userId);
          }

          updateCache(config);

          // a session a content write superseded saves to the history, when
          // the document has one; otherwise its save is a write as any other
          if (superseded && versionable) {
            try {
              supersededHead = copyContent(content);
              keepActiveSessions(config);
            } catch (RepositoryException e) {
              logError(userId, nodePath, config.getDocId(), config.getDocument().getKey(), "Error copying the head: the save replaces it", e);
            }
          }
          // update document
          saveContent(node, content, data, userId);
          supersededContentSaved = supersededHead != null;
          if(LOG.isDebugEnabled()) {
            LOG.debug("Node saved after jcr:data updated for (Node (id={},path={}), userId={})",
                      node.getUUID(), node.getPath(), userId);
          }
          long statusCode = status.getStatus() != null ? status.getStatus() : -1;
          if(LOG.isDebugEnabled()) {
            LOG.debug("Status code={} after jcr:data was saved (Node (id={},path={}), userId={})",
                      statusCode,node.getUUID(), node.getPath(), userId);
          }


          // Read eoo:versionOwner from the live node.
          // The frozen node snapshot always captures the cleared ("") value written
          // just before checkin, so it cannot detect same-user accumulation across
          // co-editing forcesave cycles. The live node holds the current session's
          // ownership state set at the end of the previous save cycle.
          String versioningUser = null;
          if (node.hasProperty("eoo:versionOwner")) {
            versioningUser = node.getProperty("eoo:versionOwner").getString();
          }

          if(LOG.isDebugEnabled()) {
            LOG.debug("VersionningUser={} after jcr:data was saved (Node (id={},path={}), userId={})",
                      versioningUser,node.getUUID(), node.getPath(), userId);
          }

          // Version accumulation for same user
          if (!status.isForcesaved() && versionable && userId.equals(versioningUser)) {
            if(LOG.isDebugEnabled()) {
              LOG.debug("We are in accumulation case, status.isForcesaved={}, versionable={}, versionningUser={} (Node (id={},path={}), userId={})",
                        status.isForcesaved(), versionable, versioningUser,node.getUUID(), node.getPath(), userId);
            }
            String versionName = node.getBaseVersion().getName();
            if (LOG.isDebugEnabled()) {
              LOG.debug("Version accumulation: removing version " + versionName + " for (Node (id={},path={}), userId={})",
                        versionName, node.getUUID(),node.getPath(),userId);
            }
            node.getVersionHistory().removeVersion(versionName);
            if (LOG.isDebugEnabled()) {
              LOG.debug("Version accumulation: Version " + versionName + " removed for (Node (id={},path={}), userId={})",
                        versionName, node.getUUID(),node.getPath(),userId);
            }
          }

          if (statusCode != 2 && !status.isForcesaved()) {
            node.setProperty("eoo:versionOwner", userId);
          } else {
            node.setProperty("eoo:versionOwner", "");
          }
          node.setProperty(EOO_ONLYOFFICE_VERSION, true);

          node.save();
          if(LOG.isDebugEnabled()) {
            LOG.debug("Node saved after update of eoo.versionOwner for (Node (id={},path={}), userId={}). Will now try to checkout if needed.",
                      node.getUUID(), node.getPath(), userId);
          }
          // manage version only if node already mix:versionable
          if (checkout(node)) {
            // Make a new version from the downloaded state
            VersionHistoryUtils.createVersion(node);
            if(LOG.isDebugEnabled()) {
              LOG.debug("New version created (Node (id={},path={}), userId={})",
                      node.getUUID(), node.getPath(), userId);
            }
            // Remove properties from node
            node.setProperty("eoo:versionOwner", "");
            node.setProperty(EOO_ONLYOFFICE_VERSION, false);
            if(LOG.isDebugEnabled()) {
              LOG.debug("Properties eoo:versionOwner removed from the node (Node (id={},path={}), userId={})",
                        node.getUUID(), node.getPath(), userId);
            }
            // Add version summary
            if (versionable && versionSummary != null) {
              String baseVersion = node.getBaseVersion().getName();
              try {
                node.getVersionHistory().addVersionLabel(baseVersion, versionSummary, false);
              } catch (Exception e) {
                LOG.debug("Cannot add version label {}", e.getMessage());
              }
            }
            node.save();
            if(LOG.isDebugEnabled()) {
              LOG.debug("Node final save (Node (id={},path={}), userId={})",
                        node.getUUID(), node.getPath(), userId);
            }
            // If the status code == 2, the EDITOR_SAVED_EVENT should be thrown.
            if (statusCode != 2) {
              if(LOG.isDebugEnabled()) {
                LOG.debug("Broacast EDITOR_VERSION_EVENT (Node (id={},path={}), userId={})",
                          node.getUUID(), node.getPath(), userId);
              }
              broadcastEvent(status, OnlyofficeEditorService.EDITOR_VERSION_EVENT);
            }
          }

          if (supersededHead != null) {
            writeBackHead(node, content, supersededHead, headModifier, headModified, userId);
            EDITOR_WRITE_KEY.set(config.getDocument().getKey());
          }
          fireSaved(status);
          if (statusCode == 2) {
            if(LOG.isDebugEnabled()) {
              LOG.debug("Broacast EDITOR_SAVED_EVENT (Node (id={},path={}), userId={})",
                        node.getUUID(), node.getPath(), userId);
            }
            broadcastEvent(status, OnlyofficeEditorService.EDITOR_SAVED_EVENT);
          }
        } catch (RepositoryException e) {
          if(LOG.isDebugEnabled()) {
            LOG.debug("RepositoryException : will try to refresh the node for JCR, without keeping changes, then throw (Node (id={},path={}), userId={})",
                      node.getUUID(), node.getPath(), userId, e);
          }
          try {
            node.refresh(false); // rollback JCR modifications
          } catch (Throwable re) {
            logError(userId, nodePath, config.getDocId(), config.getDocument().getKey(), "Error rolling back failed change", e);
          }
          if (supersededContentSaved) {
            closeSessionsAfterFailedSupersededSave(config, userId);
          }
          throw e; // let the caller handle it further
        } catch(Exception e) {
          if(LOG.isDebugEnabled()) {
            LOG.debug("Exception : (Node (id={},path={}), userId={})",
                      node.getUUID(), node.getPath(), userId, e);
          }
          logError(userId, nodePath, config.getDocId(), config.getDocument().getKey(), "Failed to comment activity", e);
          if (supersededContentSaved) {
            closeSessionsAfterFailedSupersededSave(config, userId);
          }
        } finally {
          // Remove values after usage in DocumentUdateActivityListener
          modifierConfig.setPreviousModified(null);
          SUPERSEDED_SAVE_KEPT_KEYS.remove();
          if (supersededHead != null) {
            try {
              Files.deleteIfExists(supersededHead);
            } catch (IOException e) {
              logError(userId, nodePath, config.getDocId(), config.getDocument().getKey(), "Error deleting the head's copy", e);
            }
          }
          modifierConfig.setSameModifier(null);
          if (data != null) {
            try {
              data.close();
            } catch (Throwable e) {
              logError(userId,
                       nodePath,
                       config.getDocId(),
                       config.getDocument().getKey(),
                       "Error closing exported content stream",
                       e);
            }
          }
          if (connection != null) {
            try {
              connection.disconnect();
            } catch (Throwable e) {
              logError(userId, nodePath, config.getDocId(), config.getDocument().getKey(), "Error closing export connection");
            }
          }
          try {
            if (node.isLocked() && lock.wasLocked()) {
              if(LOG.isDebugEnabled()) {
                LOG.debug("Try to unlock node (Node (id={},path={}), userId={})",
                          node.getUUID(), node.getPath(), userId);
              }
              unlock(node, lock);
              if(LOG.isDebugEnabled()) {
                LOG.debug("Node Unlocked (Node (id={},path={}), userId={})",
                          node.getUUID(), node.getPath(), userId);
              }
            }
          } catch (Throwable e) {
            logError(userId,
                     config.getPath(),
                     config.getDocId(),
                     config.getDocument().getKey(),
                     "Error unlocking edited document",
                     e);
          }
        }
      } else {
        if(LOG.isDebugEnabled()) {
          LOG.debug("Node is already locked, can do somethig (Node (id={},path={}), userId={})",
                    node.getUUID(), node.getPath(), userId);
        }
        logError(userId, config.getPath(), config.getDocId(), config.getDocument().getKey(), "Document locked");
        throw new OnlyofficeEditorException("Document locked " + nodePath);
      }
    } finally {
      if (previousWriteKey == null) {
        EDITOR_WRITE_KEY.remove();
      } else {
        EDITOR_WRITE_KEY.set(previousWriteKey);
      }
      restoreConvoState(contextState, contextProvider);
    }
  }

  /**
   * Updates config in the activeCache.
   *
   * @param config the config
   */
  protected void updateCache(Config config) {
    Map<String, Config> configs = cachedEditorConfigStorage.getConfigsByKey(config.getDocument().getKey());
    if (configs != null && !configs.isEmpty()) {
      cachedEditorConfigStorage.saveConfig(List.of(config.getDocument().getKey(), config.getDocId()), config,false);
    }
  }

  protected String addComment(String activityId, String commentText, String userId) {
    if (activityId != null && !activityId.isEmpty() && commentText != null && !commentText.trim().isEmpty()) {
      IdentityManager identityManager = WCMCoreUtils.getService(IdentityManager.class);
      org.exoplatform.social.core.identity.model.Identity identity =
                                                                   identityManager.getOrCreateIdentity(OrganizationIdentityProvider.NAME,
                                                                                                       userId,
                                                                                                       false);
      ExoSocialActivity activity = activityManager.getActivity(activityId);
      ExoSocialActivity comment = new ExoSocialActivityImpl(identity.getId(),
                                                            SPACE_APP_ID,
                                                            commentText,
                                                            null);
      activityManager.saveComment(activity, comment);
      return comment.getId();
    } else {
      LOG.warn("Cannot add comment. ActivityId and comment shouldn't be null or empty. activityId: {}, comment: {}",
               activityId,
               commentText);
      return null;
    }

  }

  /**
   * Creates a version of draft. Used to create version after manually uploaded
   * content.
   *
   * @param node the node
   * @throws RepositoryException the repository exception
   * @throws OnlyofficeEditorException the onlyoffice exception
   */
  protected void createVersionOfDraft(Node node) throws RepositoryException, OnlyofficeEditorException {
    ConversationState contextState = ConversationState.getCurrent();
    SessionProvider contextProvider = sessionProviders.getSessionProvider(null);
    String userId = node.getProperty("exo:lastModifier").getString();
    if (setUserConvoState(userId)) {
      if (LOG.isDebugEnabled()) {
        LOG.debug("Creating a version from draft. Path: " + node.getPath() + " user: " + userId);
      }
      try {
        node.save();
        if (checkout(node)) {
          node.checkin();
          node.checkout();
        }
      } catch (Exception e) {
        LOG.error("Couldnl't create a version from draft for user: " + userId);
      }
    } else {
      logError(userId, node.getPath(), node.getUUID(), null, "Cannot set conversation state");
      throw new OnlyofficeEditorException("Cannot set conversation state " + userId);
    }
    restoreConvoState(contextState, contextProvider);
  }

  /**
   * Node.
   *
   * @param workspace the workspace
   * @param path the path
   * @return the node
   * @throws BadParameterException the bad parameter exception
   * @throws RepositoryException the repository exception
   */
  protected Node node(String workspace, String path) throws BadParameterException, RepositoryException {
    SessionProvider sp = sessionProviders.getSessionProvider(null);
    if (sp == null) {
      LOG.debug("Document '{}:{}' retrieval canceled since no User Session Provider is present",
                workspace,
                path);
      return null;
    }
    Session userSession = sp.getSession(workspace, jcrService.getCurrentRepository());

    Item item = finder.findItem(userSession, path);
    if (item.isNode()) {
      return (Node) item;
    } else {
      throw new BadParameterException("Not a node " + path);
    }
  }

  /**
   * System node.
   *
   * @param workspace the workspace
   * @param path the path
   * @return the node
   * @throws BadParameterException the bad parameter exception
   * @throws RepositoryException the repository exception
   */
  protected Node systemNode(String workspace, String path) throws BadParameterException, RepositoryException {
    SessionProvider sp = sessionProviders.getSystemSessionProvider(null);
    Session sysSession = sp.getSession(workspace, jcrService.getCurrentRepository());

    Item item = finder.findItem(sysSession, path);
    if (item.isNode()) {
      return (Node) item;
    } else {
      throw new BadParameterException("Not a node " + path);
    }
  }

  /**
   * Node by UUID.
   *
   * @param workspace the workspace
   * @param uuid the UUID
   * @return the node
   * @throws RepositoryException the repository exception
   */
  protected Node nodeByUUID(String workspace, String uuid) throws RepositoryException {
    SessionProvider sp = sessionProviders.getSessionProvider(null);
    ExtendedSession userSession = (ExtendedSession) sp.getSession(workspace, jcrService.getCurrentRepository());
    return userSession.getNodeByIdentifier(uuid);
  }

  /**
   * Tells whether a content write outside the editor superseded a config's
   * session: any row of its key carries the marker, its user's included or a
   * co-editor's, closed before or by the write.
   *
   * @param config the config a save resolves to
   * @return true when its key is superseded
   */
  protected boolean isSupersededKey(Config config) {
    if (CONTENT_UPDATED_OUTSIDE_EDITOR.equals(config.getError())) {
      return true;
    }
    Map<String, Config> keyConfigs = cachedEditorConfigStorage.getConfigsByKey(config.getDocument().getKey());
    return keyConfigs != null && keyConfigs.values().stream().anyMatch(c -> CONTENT_UPDATED_OUTSIDE_EDITOR.equals(c.getError()));
  }

  /**
   * Leaves open, during a superseded session's save, the sessions of the
   * document active when it starts: they hold the head.
   *
   * @param config the superseded session's config
   */
  protected void keepActiveSessions(Config config) {
    Set<String> keptKeys = new HashSet<>();
    for (Config active : cachedEditorConfigStorage.getAllActiveConfigsByDocId(config.getDocId())) {
      keptKeys.add(active.getDocument().getKey());
    }
    SUPERSEDED_SAVE_KEPT_KEYS.set(keptKeys);
    EDITOR_WRITE_KEY.set(SUPERSEDED_SESSION_WRITE_KEY);
  }

  /**
   * Closes the sessions of a document as a content write does, when the save
   * of a session a content write superseded failed after its content was saved
   * and before the head was written back: whichever content the head holds,
   * the sessions reload it.
   *
   * @param config the superseded session's config
   * @param userId the user the save runs as
   */
  protected void closeSessionsAfterFailedSupersededSave(Config config, String userId) {
    if (SUPERSEDED_SESSION_WRITE_KEY.equals(EDITOR_WRITE_KEY.get())) {
      EDITOR_WRITE_KEY.set(config.getDocument().getKey());
      contentUpdatedOutsideEditor(config.getDocId(), userId);
    }
  }

  /**
   * Saves a document's new content, or its same content to call the
   * listeners when there is none.
   *
   * @param node the document node
   * @param content the document's jcr:content node
   * @param data the new content, or null
   * @param userId the user the save runs as
   * @throws RepositoryException if the content cannot be saved
   */
  protected void saveContent(Node node, Node content, InputStream data, String userId) throws RepositoryException {
    if (data != null) {
      content.setProperty(NodetypeConstant.JCR_DATA, data);
    } else {
      // Set the same data to call listeners
      content.setProperty(NodetypeConstant.JCR_DATA, content.getProperty(NodetypeConstant.JCR_DATA).getStream());
    }
    if(LOG.isDebugEnabled()) {
      LOG.debug("jcr:data updated for (Node (id={},path={}), userId={})",
                node.getUUID(), node.getPath(), userId);
    }
    node.save();
  }

  /**
   * Creates a temporary file that only the server's user can read and write.
   *
   * @return the file's path
   * @throws IOException if the file cannot be created
   */
  private static Path createOwnerOnlyTempFile() throws IOException {
    if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
      return Files.createTempFile("onlyoffice-head-",
                                  null,
                                  PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
    }
    // no POSIX view (Windows): the default temporary directory is the user's own
    return Files.createTempFile("onlyoffice-head-", null); // NOSONAR
  }

  /**
   * Copies a document's content to a temporary file.
   *
   * @param content the document's jcr:content node
   * @return the copy's path
   * @throws RepositoryException if the content cannot be read
   */
  protected Path copyContent(Node content) throws RepositoryException {
    Path copy;
    try {
      copy = createOwnerOnlyTempFile();
    } catch (IOException e) {
      throw new RepositoryException("Cannot create a copy of the document's content", e);
    }
    boolean written = false;
    // written into the created file: a copy that replaces it would not keep its permissions
    try {
      try (InputStream stream = content.getProperty(NodetypeConstant.JCR_DATA).getStream(); OutputStream out = Files.newOutputStream(copy)) {
        stream.transferTo(out);
      }
      // complete once both streams are closed: a close that fails leaves an incomplete copy
      written = true;
      return copy;
    } catch (IOException e) {
      throw new RepositoryException("Cannot copy the document's content", e);
    } finally {
      if (!written) {
        try {
          Files.deleteIfExists(copy);
        } catch (IOException deleteError) {
          LOG.warn("Cannot delete the incomplete copy {} of a document's content", copy, deleteError);
        }
      }
    }
  }


  /**
   * Writes a document's former head back as a new version, after a save,
   * final or forced, of a session that a content write superseded went to the
   * history.
   *
   * @param node the document node
   * @param content the document's jcr:content node
   * @param head the former head's copy
   * @param headModifier the former head's last modifier, or null
   * @param headModified the former head's last modified date, or null
   * @param userId the user the save runs as
   * @throws RepositoryException if the content cannot be written
   */
  protected void writeBackHead(Node node,
                               Node content,
                               Path head,
                               String headModifier,
                               Calendar headModified,
                               String userId) throws RepositoryException {
    try (InputStream stream = Files.newInputStream(head)) {
      Calendar writtenTime = Calendar.getInstance();
      content.setProperty(NodetypeConstant.JCR_DATA, stream);
      content.setProperty("jcr:lastModified", writtenTime);
      if (content.hasProperty("exo:dateModified")) {
        content.setProperty("exo:dateModified", writtenTime);
      }
      if (headModifier != null) {
        node.setProperty("exo:lastModifier", headModifier);
      }
      if (headModified != null) {
        node.setProperty(EXO_LAST_MODIFIED_DATE, headModified);
        if (node.hasProperty("exo:dateModified")) {
          node.setProperty("exo:dateModified", headModified);
        }
      }
      node.setProperty("eoo:versionOwner", "");
      node.setProperty(EOO_ONLYOFFICE_VERSION, false);
      node.save();
      if (checkout(node)) {
        VersionHistoryUtils.createVersion(node);
        node.save();
      }
      LOG.info("Wrote the head of document {} back after a save of a superseded session by {}", node.getUUID(), userId);
    } catch (RepositoryException e) {
      throw e;
    } catch (Exception e) {
      throw new RepositoryException("Cannot write the document's head back", e);
    }
  }

  /**
   * Checkout.
   *
   * @param node the node
   * @return true, if successful
   * @throws RepositoryException the repository exception
   */
  protected boolean checkout(Node node) throws RepositoryException {
    if (node.isNodeType("mix:versionable")) {
      if (!node.isCheckedOut()) {
        node.checkout();
      }
      return true;
    }
    return false;
  }

  /**
   * Unlock given node.
   *
   * @param node the node
   * @param lock the lock
   * @throws OnlyofficeEditorException the onlyoffice editor exception
   * @throws RepositoryException the repository exception
   */
  protected void unlock(Node node, LockState lock) throws OnlyofficeEditorException, RepositoryException {
    node.unlock();
    try {
      LockUtil.removeLock(node);
    } catch (Exception e) {
      if (RepositoryException.class.isAssignableFrom(e.getClass())) {
        throw RepositoryException.class.cast(e);
      } else {
        logError(null, node.getPath(), node.getUUID(), null, "Error removing document lock");
        throw new OnlyofficeEditorException("Error removing document lock", e);
      }
    }
  }

  /**
   * Lock the node by current user. If lock attempts will succeed in predefined
   * time this method will throw {@link OnlyofficeEditorException}. If node
   * isn't mix:lockable it will be added first and node saved.
   *
   * @param node {@link Node}
   * @param config {@link Config}
   * @return {@link Lock} acquired by current user.
   * @throws OnlyofficeEditorException the onlyoffice editor exception
   * @throws RepositoryException the repository exception
   */
  protected LockState lock(Node node, Config config) throws OnlyofficeEditorException, RepositoryException {
    if(LOG.isDebugEnabled()) {
      LOG.debug("Try to lock Node (id={},path={}). (userId={})",
                node.getUUID(), node.getPath(), config.getEditorConfig().getUser().getId());
    }
    if (!node.isNodeType("mix:lockable")) {
      if(LOG.isDebugEnabled()) {
        LOG.debug("Node (id={},path={}) is not mix:lockable, add mixin (userId={})",
                  node.getUUID(), node.getPath(), config.getEditorConfig().getUser().getId());
      }
      if (!node.isCheckedOut() && node.isNodeType("mix:versionable")) {
        if(LOG.isDebugEnabled()) {
          LOG.debug("Node (id={},path={}) is not checkouted, checkout it (userId={})",
                    node.getUUID(), node.getPath(), config.getEditorConfig().getUser().getId());
        }
        node.checkout();
        if(LOG.isDebugEnabled()) {
          LOG.debug("Node (id={},path={}) is now checkout. (userId={})",
                    node.getUUID(), node.getPath(), config.getEditorConfig().getUser().getId());
        }
      }
      node.addMixin("mix:lockable");
      node.save();
      if(LOG.isDebugEnabled()) {
        LOG.debug("Node (id={},path={}) is now mix:lockable. (userId={})",
                  node.getUUID(), node.getPath(), config.getEditorConfig().getUser().getId());
      }
    }

    LockState lock;
    int attempts = 0;
    try {
      do {
        attempts++;
        if (node.isLocked()) {
          // need wait for unlock
          if(LOG.isDebugEnabled()) {
            LOG.debug("Wait {} ms before retrying to take lock on node (id={},path={}). (userId={})",
                      LOCK_WAIT_TIMEOUT,
                      node.getUUID(),
                      node.getPath(),
                      config.getEditorConfig().getUser().getId());
          }
          Thread.sleep(LOCK_WAIT_TIMEOUT);
          lock = null;
        } else {
          try {
            if (LOG.isDebugEnabled()) {
              LOG.debug("Node (id={},path={}) is not locked, take the lock. (userId={})",
                        node.getUUID(), node.getPath(), config.getEditorConfig().getUser().getId());
            }
            Lock jcrLock = node.lock(true, false);
            if (LOG.isDebugEnabled()) {
              LOG.debug("Node (id={},path={}) is now locked. (userId={})",
                        node.getUUID(), node.getPath(), config.getEditorConfig().getUser().getId());
            }
            lock = new LockState(jcrLock);
          } catch (Exception e) {
            LOG.warn("Unable to get the lock on node (id={},path={}). Probably because on concurrent access. (userId={})",
                     node.getUUID(), node.getPath(), config.getEditorConfig().getUser().getId(), e);
            lock = null;

          }
        }
      } while (lock == null && attempts <= LOCK_WAIT_ATTEMTS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      logError(config.getEditorConfig().getUser().getId(),
               node.getPath(),
               node.getUUID(),
               config.getDocument().getKey(),
               "Error waiting for a lock");
      throw new OnlyofficeEditorException("Error waiting for lock of " + nodePath(config.getWorkspace(), config.getPath()), e);
    }
    return lock == null ? new LockState() : lock;
  }

  /**
   * Validate user.
   *
   * @param userId the user id
   * @param config the config
   * @throws BadParameterException if user not found
   * @throws OnlyofficeEditorException if error searching user in organization
   *           service
   */
  protected void validateUser(String userId, Config config) throws BadParameterException, OnlyofficeEditorException {
    User user = getUser(userId);
    if (user == null) {
      LOG.warn("Attempt to access editor document (" + nodePath(config) + ") under not existing user " + userId);
      throw new BadParameterException("User not found for " + config.getDocument().getTitle());
    }
  }

  /**
   * Gets platform language of user. In case of any errors return null.
   *
   * @param userId user Id
   * @return the platform language
   */
  public static String getUserLanguage(String userId) {
    LocaleContextInfo localeCtx = LocaleContextInfoUtils.buildLocaleContextInfo(userId);
    LocalePolicy localePolicy = ExoContainerContext.getCurrentContainer().getComponentInstanceOfType(LocalePolicy.class);
    String lang = Locale.getDefault().getLanguage();
    if(localePolicy != null) {
      Locale locale = localePolicy.determineLocale(localeCtx);
      lang = locale.getLanguage();
      // In case of pt_PT or cn_TW we have to add the country
      // as detailed in https://api.onlyoffice.com/editors/config/editor#lang
      if("PT".equalsIgnoreCase(locale.getCountry()) || "TW".equalsIgnoreCase(locale.getCountry())) {
        lang = locale.getLanguage() + "-" + locale.getCountry();
      }
    }
    return lang;
  }

  /**
   * Platform url.
   *
   * @param schema the schema
   * @param host the host
   * @param port the port
   * @return the string builder
   */
  protected StringBuilder platformUrl(String schema, String host, int port) {
    StringBuilder platformUrl = new StringBuilder();
    platformUrl.append(schema);
    platformUrl.append("://");
    platformUrl.append(host);
    if (port >= 0 && port != 80 && port != 443) {
      platformUrl.append(':');
      platformUrl.append(port);
    }
    platformUrl.append('/');
    platformUrl.append(PortalContainer.getCurrentPortalContainerName());

    return platformUrl;
  }

  /**
   * ECMS explorer page URL.
   *
   * @param schema the schema
   * @param host the host
   * @param port the port
   * @param ecmsURL the ECMS URL
   * @return the string builder
   */
  @Deprecated
  protected StringBuilder explorerUrl(String schema, String host, int port, String ecmsURL) {
    StringBuilder explorerUrl = new StringBuilder();
    explorerUrl.append(schema);
    explorerUrl.append("://");
    explorerUrl.append(host);
    if (port >= 0 && port != 80 && port != 443) {
      explorerUrl.append(':');
      explorerUrl.append(port);
    }
    explorerUrl.append(ecmsURL);
    return explorerUrl;
  }

  /**
   * Explorer uri.
   *
   * @param schema the schema
   * @param host the host
   * @param port the port
   * @param ecmsLink the ecms link
   * @return the uri
   */
  protected URI explorerUri(String schema, String host, int port, String ecmsLink) {
    URI uri;
    try {
      ecmsLink = ecmsLink != null ? URLDecoder.decode(ecmsLink, StandardCharsets.UTF_8.name()) : "";
      String[] linkParts = ecmsLink.split("\\?");
      if (linkParts.length >= 2) {
        uri = new URI(schema, null, host, port, linkParts[0], linkParts[1], null);
      } else {
        uri = new URI(schema, null, host, port, ecmsLink, null, null);
      }
    } catch (Exception e) {
      LOG.warn("Error creating document URI", e);
      try {
        uri = URI.create(ecmsLink);
      } catch (Exception e1) {
        if (LOG.isDebugEnabled()) {
          LOG.debug("Error creating document URI from ECMS link and after error: " + e.getMessage(), e1);
        }
        uri = null;
      }
    }
    return uri;
  }

  /**
   * ECMS explorer page relative URL (within the Platform).
   *
   * @param jcrPath the jcr path
   * @return the string
   */
  protected String explorerLink(String jcrPath) {
    try {
      return documentService.getLinkInDocumentsApp(jcrPath);
    } catch (Exception e) {
      LOG.warn("Error creating document link for " + jcrPath, e);
      return new StringBuilder().append('/').append(PortalContainer.getCurrentPortalContainerName()).toString();
    }
  }

  /**
   * Platform REST URL.
   *
   * @param platformUrl the platform URL
   * @return the string builder
   */
  protected StringBuilder platformRestUrl(CharSequence platformUrl) {
    StringBuilder restUrl = new StringBuilder(platformUrl);
    restUrl.append('/');
    restUrl.append(PortalContainer.getCurrentRestContextName());

    return restUrl;
  }

  /**
   * Broadcasts an event using the listenerService.
   * 
   * @param status the status
   * @param eventType the eventType
   */
  protected void broadcastEvent(DocumentStatus status, String eventType) {
    try {
      if (LOG.isDebugEnabled()) {
        LOG.debug("Fire {} event. DocumentStatus: {}", eventType, status.toJSON());
      }
      listenerService.broadcast(eventType, this, status);
    } catch (Exception e) {
      LOG.error("Error firing listener with Onlyoffice {} event for user: {}, document: {}",
                eventType,
                status.getConfig().getEditorConfig().getUser().getId(),
                status.getConfig().getDocId(),
                e);
    }
  }

  /**
   * Fire created.
   *
   * @param status the status
   */
  protected void fireCreated(DocumentStatus status) {
    for (OnlyofficeEditorListener l : listeners) {
      try {
        l.onCreate(status);
      } catch (Throwable t) {
        LOG.warn("Creation listener error", t);
      }
    }
  }

  /**
   * Fire get.
   *
   * @param status the status
   */
  protected void fireGet(DocumentStatus status) {
    for (OnlyofficeEditorListener l : listeners) {
      try {
        l.onGet(status);
      } catch (Throwable t) {
        LOG.warn("Read (Get) listener error", t);
      }
    }
  }

  /**
   * Fire joined.
   *
   * @param status the status
   */
  protected void fireJoined(DocumentStatus status) {
    for (OnlyofficeEditorListener l : listeners) {
      try {
        l.onJoined(status);
      } catch (Throwable t) {
        LOG.warn("User joining listener error", t);
      }
    }
  }

  /**
   * Fire leaved.
   *
   * @param status the status
   */
  protected void fireLeaved(DocumentStatus status) {
    for (OnlyofficeEditorListener l : listeners) {
      try {
        l.onLeaved(status);
      } catch (Throwable t) {
        LOG.warn("User leaving listener error", t);
      }
    }
  }

  /**
   * Fire saved.
   *
   * @param status the status
   */
  protected void fireSaved(DocumentStatus status) {
    for (OnlyofficeEditorListener l : listeners) {
      try {
        l.onSaved(status);
      } catch (Throwable t) {
        LOG.warn("Saving listener error", t);
      }
    }
  }

  /**
   * Fire content updated outside the editor.
   *
   * @param status the status
   */
  protected void fireContentUpdatedOutsideEditor(DocumentStatus status) {
    for (OnlyofficeEditorListener l : listeners) {
      try {
        l.onContentUpdatedOutsideEditor(status);
      } catch (Throwable t) {
        LOG.warn("Content updated outside the editor listener error", t);
      }
    }
  }

  /**
   * Fire error.
   *
   * @param status the status
   */
  protected void fireError(DocumentStatus status) {
    for (OnlyofficeEditorListener l : listeners) {
      try {
        l.onError(status);
      } catch (Throwable t) {
        LOG.warn("Error listener error", t);
      }
    }
  }

  /**
   * Find or create user identity.
   *
   * @param userId the user id
   * @return the identity can be null if not found and cannot be created via
   *         current authenticator
   */
  protected Identity userIdentity(String userId) {
    Identity userIdentity = identityRegistry.getIdentity(userId);
    if (userIdentity == null) {
      // We create user identity by authenticator, but not register it in the
      // registry
      try {
        if (LOG.isDebugEnabled()) {
          LOG.debug("User identity not registered, trying to create it for: " + userId);
        }
        userIdentity = authenticator.createIdentity(userId);
      } catch (Exception e) {
        LOG.warn("Failed to create user identity: " + userId, e);
      }
    }
    return userIdentity;
  }

  /**
   * Get lower case copy of the given string.
   *
   * @param str the str
   * @return the string
   */
  protected String lowerCase(String str) {
    return str.toUpperCase().toLowerCase();
  }

  /**
   * Editor URL path.
   *
   * @param docId the doc id
   * @return the string
   */
  protected String editorURLPath(String docId) throws EditorLinkNotFoundException {
    String portalName;
    try {
      portalName = getCurrentPortalName();
    } catch (Exception e) {
      LOG.error("Cannot get current portal owner {}", e.getMessage());
      throw new EditorLinkNotFoundException("Editor link not found - cannot get current portal owner");
    }
    return new StringBuilder().append('/').append(portalName).append("/oeditor?docId=").append(docId).toString();
  }

  /**
   * Logs editor errors.
   *
   * @param userId the userId
   * @param path the path
   * @param docId the docId
   * @param key the key
   * @param reason the reason
   */
  protected void logError(String userId, String path, String docId, String key, String reason) {
    LOG.error("Editor error: " + reason + " [UserId: " + userId + ", docId: " + docId + ", path: " + path + ", key: " + key
        + "]");
  }

  protected void logError(String userId, String path, String docId, String key, String reason, Throwable e) {
    LOG.error("Editor error: " + reason + " [UserId: " + userId + ", docId: " + docId + ", path: " + path + ", key: " + key
              + "]", e);
  }

  /**
   * Sets ConversationState by userId.
   *
   * @param userId the userId
   * @return true if successful, false when the user is not found
   */
  @SuppressWarnings("deprecation")
  protected boolean setUserConvoState(String userId) {
    Identity userIdentity = userIdentity(userId);
    if (userIdentity != null) {
      ConversationState state = new ConversationState(userIdentity);
      // Keep subject as attribute in ConversationState.
      state.setAttribute(ConversationState.SUBJECT, userIdentity.getSubject());
      ConversationState.setCurrent(state);
      SessionProvider userProvider = new SessionProvider(state);
      sessionProviders.setSessionProvider(null, userProvider);
      return true;
    }
    LOG.warn("User identity not found " + userId + " for setting conversation state");
    return false;
  }

  /**
   * Restores the conversation state. Closes the user provider found in the
   * thread's slot when it is not the caller's.
   * 
   * @param contextState the contextState
   * @param contextProvider the contextProvider
   */
  protected void restoreConvoState(ConversationState contextState, SessionProvider contextProvider) {
    SessionProvider userProvider = detachConvoState(contextState, contextProvider);
    if (userProvider != null) {
      userProvider.close();
    }
  }

  /**
   * Restores the conversation state and the caller's session provider without
   * closing the user provider {@link #setUserConvoState(String)} created: the
   * caller that still reads from its sessions closes it itself.
   *
   * @param contextState the contextState
   * @param contextProvider the contextProvider
   * @return the user provider that was in the thread's slot and is not the
   *         caller's, or null when none
   */
  protected SessionProvider detachConvoState(ConversationState contextState, SessionProvider contextProvider) {
    SessionProvider userProvider = sessionProviders.getSessionProvider(null);
    ConversationState.setCurrent(contextState);
    sessionProviders.setSessionProvider(null, contextProvider);
    return userProvider == contextProvider ? null : userProvider;
  }

  /**
   * Initializes fileTypes map
   */
  protected void initFileTypes() {
    fileTypes.put("docx", TYPE_TEXT);
    fileTypes.put("doc", TYPE_TEXT);
    fileTypes.put("odt", TYPE_TEXT);
    fileTypes.put("txt", TYPE_TEXT);
    fileTypes.put("rtf", TYPE_TEXT);
    fileTypes.put("mht", TYPE_TEXT);
    fileTypes.put("html", TYPE_TEXT);
    fileTypes.put("htm", TYPE_TEXT);
    fileTypes.put("epub", TYPE_TEXT);
    fileTypes.put("pdf", TYPE_PDF);
    fileTypes.put("djvu", TYPE_TEXT);
    fileTypes.put("xps", TYPE_TEXT);
    fileTypes.put("docxf", TYPE_TEXT);
    fileTypes.put("oform", TYPE_TEXT);
    // Speadsheet formats
    fileTypes.put("xlsx", TYPE_SPREADSHEET);
    fileTypes.put("xls", TYPE_SPREADSHEET);
    fileTypes.put("ods", TYPE_SPREADSHEET);
    // Presentation formats
    fileTypes.put("pptx", TYPE_PRESENTATION);
    fileTypes.put("ppt", TYPE_PRESENTATION);
    fileTypes.put("ppsx", TYPE_PRESENTATION);
    fileTypes.put("pps", TYPE_PRESENTATION);
    fileTypes.put("odp", TYPE_PRESENTATION);
    fileTypes.put("potx", TYPE_PRESENTATION);
  }

  /**
   * Gets documentserver host name.
   *
   * @param dsSchema the dsSchema
   * @param dsHost the dsHost
   * @return hostname
   * @throws ConfigurationException the configurationException
   */
  protected String getDocumentserverHost(String dsSchema, String dsHost) throws ConfigurationException {
    if (dsSchema == null || (dsSchema = dsSchema.trim()).length() == 0) {
      dsSchema = "http";
    }
    if (dsHost == null || (dsHost = dsHost.trim()).length() == 0) {
      throw new ConfigurationException("Configuration of " + CONFIG_DS_HOST + " required");
    }
    int portIndex = dsHost.indexOf(HTTP_PORT_DELIMITER);
    if (portIndex > 0) {
      // cut port from DS host to use in canDownloadBy() method
      return dsHost.substring(0, portIndex);
    }
    return dsHost;
  }

  /**
   * Gets allowed hosts.
   *
   * @param dsAllowedHost the dsAllowedHost
   * @return allowed hosts
   */
  protected Set<String> getDocumentserverAllowedHosts(String dsAllowedHost) {
    if (dsAllowedHost != null && !dsAllowedHost.isEmpty()) {
      Set<String> allowedhosts = new HashSet<>();
      for (String ahost : dsAllowedHost.split(",")) {
        ahost = ahost.trim();
        if (!ahost.isEmpty()) {
          allowedhosts.add(lowerCase(ahost));
        }
      }
      return Collections.unmodifiableSet(allowedhosts);
    } else {
      return Collections.emptySet();
    }
  }

  /**
   * Gets drive.
   *
   * @param node the node
   * @return the drive name
   */
  protected String getDrive(Node node) {
    try {
      DriveData driveData = documentService.getDriveOfNode(node.getPath());
      String drive = "";
      if (driveData != null) {
        String driveName = driveData.getName();
        // User's documents
        if (node.getPath().startsWith(usersPath)) {
          drive = driveName;
          // Spaces's documents
        } else if (driveName.startsWith(".spaces.")) {
          String spacePrettyName = driveName.substring(driveName.lastIndexOf(".") + 1);
          Space space = spaceService.getSpaceByPrettyName(spacePrettyName);
          if (space != null) {
            drive = "spaces/" + space.getPrettyName();
          } else {
            LOG.warn("Cannot find space by pretty name {}", spacePrettyName);
            drive = spacePrettyName;
          }
          // Group's documents
        } else if (driveName.startsWith(".platform.")) {
          String groupId = driveName.replaceAll("\\.", "/");
          Group group = organization.getGroupHandler().findGroupById(groupId);
          if (group != null) {
            drive = group.getLabel();
          } else {
            LOG.warn("Cannot find group by id {}", groupId);
            drive = groupId;
          }
        } else {
          drive = driveData.getName();
        }
      }
      return drive;
    } catch (Exception e) {
      LOG.error("Error occured while getting drive", e);
      return null;
    }
  }

  /**
   * Gets display path. 
   *
   * @param node the node
   * @param userId the userId
   * @return the display path
   */
  protected String getDisplayPath(Node node, String userId) {
    try {
      DriveData driveData = documentService.getDriveOfNode(node.getPath());
      List<String> elems = Arrays.asList(node.getPath().split("/"));
      String parentFolder;
      try {
        parentFolder = node.getParent().getProperty("exo:title").getString();
      } catch (Exception e) {
        LOG.debug("Couldn't get exo:title from node parent. Node {}, message {}", node.getPath(), e.getMessage());
        parentFolder = elems.get(elems.size() - 2);
      }
      String title = node.hasProperty("exo:title") ? node.getProperty("exo:title").getString() : elems.get(elems.size() - 1);
      String drive = "";
      if (driveData != null) {
        String driveName = driveData.getName();
        // User's documents
        if (node.getPath().startsWith(usersPath)) {
          drive = driveName;
          // Shared document
          if (!userId.equals(getUserId(node.getPath()))) {
            Node symlink = getSymlink(node, userId);
            if (symlink != null && !StringUtils.equals(symlink.getPath(), node.getPath())) {
              return getDisplayPath(symlink, userId);
            } else if (symlink == null) {
              parentFolder = HIDDEN_FOLDER;
            }
          }
          // Spaces's documents
        } else if (driveName.startsWith(".spaces.")) {
          String spacePrettyName = driveName.substring(driveName.lastIndexOf(".") + 1);
          Space space = spaceService.getSpaceByPrettyName(spacePrettyName);
          if (space != null) {
            drive = "spaces/" + space.getDisplayName();
          } else {
            LOG.warn("Cannot find space by pretty name {}", spacePrettyName);
            drive = spacePrettyName;
          }
          // Group's documents
        } else if (driveName.startsWith(".platform.")) {
          String groupId = driveName.replaceAll("\\.", "/");
          Group group = organization.getGroupHandler().findGroupById(groupId);
          if (group != null) {
            drive = group.getLabel();
          } else {
            LOG.warn("Cannot find group by id {}", groupId);
            drive = groupId;
          }
        } else {
          drive = driveData.getName();
        }
      }
      if (!node.getPath().startsWith(usersPath) && !canAccessDocumentLocation(node, userId)) {
        // a user who cannot browse the folder is told neither its name nor the
        // space or group whose drive holds it
        drive = "";
        parentFolder = HIDDEN_FOLDER;
      }
      return drive + ":" + parentFolder + "/" + title;
    } catch (Exception e) {
      LOG.error("Error occured while creating display path", e);
      return null;
    }
  }

  /**
   * Gets parent folder of the file based on file preferences
   * @param node the node
   * @param userId the userId
   * @return the Node
   * @throws Exception the exception
   */
  protected Node getSymlink(Node node, String userId) throws Exception {
    if (node.hasNode("eoo:preferences")) {
      Node filePreferences = node.getNode("eoo:preferences");
      if (filePreferences.hasNode(userId)) {
        Node userPreferences = filePreferences.getNode(userId);
        String path = userPreferences.getProperty("path").getString();
        return (Node) node.getSession().getItem(path);
      }
    }
    return null;
  }

  /**
   * Gets userId from node path.
   * 
   * @param path the node path
   * @return the userId
   */
  protected String getUserId(String path) {
    List<String> elems = Arrays.asList(path.split("/"));
    int position = 2;
    while (elems.get(position).endsWith("_")) {
      position++;
    }
    return elems.get(position);
  }

  /**
   * Gets comment of last version of node
   *
   * @param node the node
   * @return the comment or null
   */
  protected String nodeComment(Node node) {
    try {
      if (node.hasProperty("eoo:commentId")) {
        String commentId = node.getProperty("eoo:commentId").getString();
        if (commentId != null && !commentId.isEmpty()) {
          ExoSocialActivity comment = activityManager.getActivity(commentId);
          return comment != null ? comment.getTitle() : null;
        }
      }
    } catch (Exception e) {
      LOG.warn("Cannot get eoo:commentId of node.", e);
    }
    return null;
  }

  /**
   * Checks if current user can rename the document: the rename moves the
   * document within its folder and sets its name properties with the user's
   * own session, so the user needs to add nodes to and set properties on the
   * folder, and to remove and set properties on the document.
   *
   * @param node the node
   * @return true if user can rename
   */
  protected boolean canRenameDocument(Node node) {
    try {
      NodeImpl parent = (NodeImpl) node.getParent();
      return parent.hasPermission(PermissionType.READ) && parent.hasPermission(PermissionType.ADD_NODE)
          && parent.hasPermission(PermissionType.SET_PROPERTY) && ((NodeImpl) node).hasPermission(PermissionType.REMOVE)
          && ((NodeImpl) node).hasPermission(PermissionType.SET_PROPERTY);
    } catch (Exception e) {
      return false;
    }
  }

  /**
   * Gets lastmodified from node.
   *
   * @param node the node
   * @return the lastmodified
   * @throws ValueFormatException the valueFormatException
   * @throws PathNotFoundException the pathNotFoundException
   * @throws RepositoryException the repositoryException
   */
  protected String getLastModified(Node node) throws ValueFormatException, PathNotFoundException, RepositoryException {
    if (node.hasProperty(EXO_LAST_MODIFIED_DATE)) {
      Calendar date = node.getProperty(EXO_LAST_MODIFIED_DATE).getDate();
      Locale locale = null;
      try {
        PortalRequestContext portalRequestContext = getPortalRequestContext();
        if (portalRequestContext != null) {
          locale = portalRequestContext.getLocale();
        }
      } catch (Exception e) {
        LOG.debug("Cannot get locale from portal request context", e);
      }
      if (locale == null) {
        locale = Locale.getDefault();
        LOG.debug("Not a WebUI context request, using default one: {}", locale.getDisplayLanguage());
      }
      SimpleDateFormat dateFormat = new SimpleDateFormat(LAST_EDITED_DATE_FORMAT, locale);
      return dateFormat.format(date.getTimeInMillis());
    }
    return null;
  }

  /**
   * Gets last modifier display name from node.
   * 
   * @param node the node.
   * @return the display name of last modifier
   * @throws ValueFormatException the valueFormatException
   * @throws PathNotFoundException the pathNotFoundException
   * @throws RepositoryException the repositoryException
   * @throws OnlyofficeEditorException the onlyofficeEditorException
   */
  protected String getLastModifier(Node node) throws ValueFormatException,
                                              PathNotFoundException,
                                              RepositoryException,
                                              OnlyofficeEditorException {
    if (node.hasProperty("exo:lastModifier")) {
      String lastModifierId = node.getProperty("exo:lastModifier").getString();
      User modifier = getUser(lastModifierId);
      if (modifier != null) {
        return modifier.getDisplayName();
      }
    }
    return null;
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public DocumentContent getDocumentContent(String workspace,
                                            String fileId) throws IllegalAccessException,
                                                           OnlyofficeEditorException {
    try {
      Node node = getDocumentById(workspace, fileId);
      boolean frozenFile = node.isNodeType(NodetypeConstant.NT_FROZEN_NODE) && node.hasProperty("jcr:frozenPrimaryType")
          && NodetypeConstant.NT_FILE.equals(node.getProperty("jcr:frozenPrimaryType").getString());
      if (!node.isNodeType(NodetypeConstant.NT_FILE) && !frozenFile) {
        throw new DocumentNotFoundException("Not a file: " + fileId);
      }
      // The access check of a version download is this read of its live
      // document with the session of the caller: a version is under the version
      // storage, which the caller's rights on the document do not govern, so a
      // version of a document the caller cannot read is not found
      Node document = frozenFile ? node.getSession().getNodeByUUID(node.getProperty(JCR_FROZEN_UUID).getString()) : node;
      // Nobody downloads a document of a space keeping its documents inside,
      // nor one of its versions, decided before its content is read and
      // before the suspension of downloads, so that its refusal is logged
      // (EXO-93225)
      getDocumentSpaceGuard().checkCanDownload(node, DocumentSpaceGuard.DOWNLOAD_ACTION);
      if (isSuspendDownloadDocument()) {
        throw new IllegalAccessException("The download of documents is suspended");
      }
      Node content = node.getNode(NodetypeConstant.JCR_CONTENT);
      InputStream data = content.getProperty(NodetypeConstant.JCR_DATA).getStream();
      String mimeType = content.hasProperty("jcr:mimeType") ? content.getProperty("jcr:mimeType").getString()
                                                            : "application/octet-stream";
      String name = downloadFileName(document);
      return new DocumentContent() {
        @Override
        public InputStream getData() {
          return data;
        }

        @Override
        public String getType() {
          return mimeType;
        }

        @Override
        public String getName() {
          return name;
        }
      };
    } catch (AccessDeniedException | PathNotFoundException | ItemNotFoundException | NoSuchWorkspaceException e) {
      LOG.debug("Document not downloaded for fileId: {}, workspace: {}", fileId, workspace, e);
      throw new DocumentNotFoundException("The document not found with uuid: " + fileId);
    } catch (RepositoryException e) {
      throw new OnlyofficeEditorException("Cannot read the document content for fileId: " + fileId, e);
    }
  }

  private String downloadFileName(Node node) throws RepositoryException {
    String fileName = node.hasProperty("exo:title") ? node.getProperty("exo:title").getString() : node.getName();
    try {
      // the name of an old uploaded file can be already encoded
      fileName = URLDecoder.decode(fileName, StandardCharsets.UTF_8);
    } catch (IllegalArgumentException _) {
      LOG.debug("The file name is already decoded");
    }
    fileName = Text.unescapeIllegalJcrChars(fileName);
    // the asterisk is left as is by the encoder, and is not allowed in an extended parameter value
    return URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20").replace("*", "%2A");
  }

  protected boolean isSuspendDownloadDocument() {
    SettingService settingService = CommonsUtils.getService(SettingService.class);
    SettingValue<?> settingValue = settingService.get(Context.GLOBAL.id("downloadDocumentStatus"),
            Scope.APPLICATION.id("downloadDocumentStatus"),
            "exo:downloadDocumentStatus");
    return settingValue != null && !settingValue.getValue().toString().isEmpty() ? Boolean.valueOf(settingValue.getValue().toString()) : false;
  }

  /**
   * Tells whether a document lies in a space keeping its documents inside,
   * from the space's committed setting, as a refusal of its download decides
   * it. A document whose space cannot be read is taken to lie in one: its
   * opening is not refused, only its download and print.
   *
   * @param node the document opened, or one of its versions
   * @return true when the document is neither downloaded nor printed
   */
  protected boolean isDocumentKeptInside(Node node) {
    try {
      return getDocumentSpaceGuard().getKeptInsideSpace(node, new HashMap<>()) != null;
    } catch (RepositoryException | RuntimeException e) {
      LOG.warn("The space of a document could not be read: its download and print are turned off", e);
      return true;
    }
  }

  /**
   * Gives a config obtained for an opening the permissions decided for that
   * opening, kept to its editing or form filling. Its stored copy is not their
   * reference: a copy read back from the database, or made for a co-editor,
   * carries no restriction of its own.
   *
   * @param config the config the user opens the document with
   * @param suspended true while the administrator suspends the download
   * @param keptInside true when the document's space keeps its documents
   *          inside
   */
  protected void decideDownload(Config config, boolean suspended, boolean keptInside) {
    Config.Document.Permissions current = config.getDocument().getPermissions();
    Config.Document.Permissions decided = Config.Document.Permissions.of(current.isFillForms(),
                                                                         current.isEdit(),
                                                                         suspended,
                                                                         keptInside);
    if (decided.getClass() != current.getClass()) {
      config.setPermissions(decided, documentserverSecret);
    }
  }

  /**
   * @return the guard deciding, under "Keep documents inside the space",
   *         whether a document may be downloaded
   */
  protected DocumentSpaceGuard getDocumentSpaceGuard() {
    return DocumentSpaceGuard.getInstance();
  }

  private String getCurrentPortalName() {
    PortalRequestContext portalRequestContext = getPortalRequestContext();
    if (portalRequestContext != null) {
      return portalRequestContext.getPortalOwner();
    } else {
      LayoutService layoutService = WCMCoreUtils.getService(LayoutService.class);
      UserPortalConfigService userPortalConfigService = ExoContainerContext.getService(UserPortalConfigService.class);
      String defaultPortal = userPortalConfigService.getMetaPortal();

      UserACL userACL = ExoContainerContext.getService(UserACL.class);

      // Retrieve the list of accessible portals by current user (defined in
      // ConservationState.getCurrent())
      PortalConfig portalConfig = layoutService.getPortalConfig(SiteType.PORTAL.key(defaultPortal));
      if (portalConfig != null && userACL.hasAccessPermission(portalConfig, getCurrentIdentity())) {
        return defaultPortal;
      } else {
        int offset = 0;
        int limit = 20;
        List<String> portalNames;
        do {
          portalNames = layoutService.getSiteNames(SiteType.PORTAL, offset, limit);
          String defaultUserPortalName = portalNames.stream().filter(portalName -> {
            PortalConfig userPortalConfig = layoutService.getPortalConfig(SiteType.PORTAL.key(portalName));
            return userPortalConfig != null && userACL.hasAccessPermission(userPortalConfig, getCurrentIdentity());
          }).findFirst().orElse(null);
          if (defaultUserPortalName != null) {
            return defaultUserPortalName;
          } else {
            offset += limit;
          }
        } while (portalNames.size() == limit);
        return null;
      }
    }
  }

  private PortalRequestContext getPortalRequestContext() {
    RequestContext currentInstance = RequestContext.getCurrentInstance();
    while (currentInstance != null && !(currentInstance instanceof PortalRequestContext)) {
      currentInstance = currentInstance.getParentAppRequestContext();
    }
    return (PortalRequestContext) currentInstance;
  }

  private Identity getCurrentIdentity() {
    ConversationState conversationState = ConversationState.getCurrent();
    return conversationState == null ? null : conversationState.getIdentity();
  }

  @Override
  public byte[] convertNodeContentToPdf(Node node, String userId) throws RepositoryException {

    String originalFileType ;
    String fileMimeType = node.getNode(NodetypeConstant.JCR_CONTENT).getProperty("jcr:mimeType").getString();
    if (fileMimeType.equals("application/vnd.openxmlformats-officedocument.wordprocessingml.document")) {
      originalFileType="docxf";
    } else if (fileMimeType.equals("application/vnd.openxmlformats-officedocument.wordprocessingml.document.form")) {
      originalFileType="oform";
    } else {
      originalFileType="docx";
    }
    return convertNodeContent(node, "pdf", originalFileType, userId);
  }

  @Override
  public byte[] convertNodeContent(Node node, String format, String originalFileType, String userId) {
    HttpURLConnection connection = null;
    try {
      LOG.debug("Convert Node {}",node.getPath());

      Config config = createConfigForConversion(userId,node);


      if (originalFileType!=null) {
        String key = config.getDocument().getKey();
        String documentUrl = config.getDocument().getUrl();
        LOG.debug("Node {}, generatedId={}, originalFileType={}, convertUrl={}, documentUrl={}",node.getPath(),key,originalFileType,this.convertUrl, documentUrl);

        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("filetype", originalFileType);
        claims.put("outputtype", format);
        claims.put("key", key);
        claims.put("url", documentUrl);
        String json = new JSONObject(claims).toString();

        byte[] postDataBytes = json.toString().getBytes("UTF-8");

        URL url = new URL(convertUrl);
        connection = (HttpURLConnection) url.openConnection();
        connection.setRequestMethod("POST");
        connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        connection.setRequestProperty("Content-Length", String.valueOf(postDataBytes.length));
        connection.setDoOutput(true);
        connection.setDoInput(true);

        connection.setRequestProperty(AUTHORIZATION_HEADER,
                                      BEARER_PREFIX + documentServerTokens.sign(claims, DocumentServerOperation.CONVERTER));

        try (OutputStream outputStream = connection.getOutputStream()) {
          outputStream.write(postDataBytes);
        } catch (Exception e) {
          LOG.error("Error occured while sending request to Document Server: ", e);
        }
        // read the response
        InputStream in = new BufferedInputStream(connection.getInputStream());
        String response = IOUtils.toString(in, "UTF-8");
        if (LOG.isDebugEnabled()) {
          LOG.debug("Convert service responded on convert command: " + response);
        }
        JSONObject responseJson = new JSONObject(response);
        if (responseJson.has("fileUrl")) {
          String convertedFileUrl = responseJson.getString("fileUrl");
          byte[] convertedFile = downloadConvertedFile(convertedFileUrl);
          return convertedFile;
        }

      }
    } catch (Exception e) {
      LOG.error("Error in sending convert command", e);
    } finally {
      if (connection != null) {
        connection.disconnect();
      }
    }
    return null;
  }


  private byte[] downloadConvertedFile(String convertedFileUrl) {
    HttpURLConnection connection = null;
    try {
      URL url = new URL(convertedFileUrl);
      connection = (HttpURLConnection) url.openConnection();
      connection.setRequestMethod("GET");
      InputStream in = new BufferedInputStream(connection.getInputStream());
      return IOUtils.toByteArray(in);
    } catch (Exception e) {
      LOG.error("Unable to download converted file", e);
    } finally {
      if(connection!=null) {
        connection.disconnect();
      }
    }
    return null;
  }

  @Override
  public byte[] runDocBuilderScript(String scriptBody,
                                    Map<String, byte[]> assets,
                                    String outputFormat,
                                    String outputName,
                                    String userId) {
    if (scriptBody == null || scriptBody.trim().isEmpty()) {
      throw new IllegalArgumentException("The Document Builder script is empty; nothing to run.");
    }
    String base = getDocBuilderBaseUrl(isCluster());
    String rest = PortalContainer.getCurrentRestContextName();
    String uid = (userId == null || userId.trim().isEmpty()) ? "null" : userId;
    long expiresAt = System.currentTimeMillis() + DOCBUILDER_ASSET_TTL_MS;
    List<String> stagedKeys = new ArrayList<>();
    try {
      // 1) Stage every referenced asset (existing file to modify, images) and
      // substitute its @@ASSET:<name>@@ placeholder with a short-lived, single-use,
      // token-guarded URL. The Document Server fetches in-script URLs WITHOUT an
      // Authorization header, so the signed token is carried as a query parameter
      // that the content endpoint validates through validateToken.
      String resolvedScript = scriptBody;
      if (assets != null) {
        for (Map.Entry<String, byte[]> entry : assets.entrySet()) {
          String name = entry.getKey();
          byte[] data = entry.getValue();
          if (data == null) {
            continue;
          }
          String key = stageDocBuilderAsset(data, mimeForAsset(name), expiresAt);
          stagedKeys.add(key);
          String cleanUrl = docBuilderAssetUrl(base, rest, uid, key);
          String assetUrl = cleanUrl + "?token=" + signKeyToken(key, expiresAt);
          resolvedScript = resolvedScript.replace("@@ASSET:" + name + "@@", assetUrl);
        }
      }
      // 2) Stage the resolved script itself. The Document Server fetches the
      // script URL WITH an Authorization: Bearer <jwt operation=download,
      // payload.url=scriptUrl> header it signs itself, which the content
      // endpoint accepts as a download token whose url is this content URL.
      String scriptKey = stageDocBuilderAsset(resolvedScript.getBytes(StandardCharsets.UTF_8), "text/plain", expiresAt);
      stagedKeys.add(scriptKey);
      String scriptUrl = docBuilderAssetUrl(base, rest, uid, scriptKey);
      // 3) Run the builder and download the produced file.
      byte[] result = postDocBuilder(scriptUrl, outputName);
      if (result == null || result.length == 0) {
        throw new IllegalStateException("The Document Server ran the Document Builder but returned no file. "
            + "Verify the operations are valid for a " + outputFormat + " document.");
      }
      return result;
    } finally {
      // Defensive cleanup: single-use fetch already removes each key; this drops
      // any asset the Document Server never fetched (e.g. on failure).
      for (String key : stagedKeys) {
        docBuilderAssets.remove(key);
      }
    }
  }

  /**
   * @param cluster whether the platform runs as a cluster
   * @return the URL the Document Server fetches this node's staged assets at,
   *         without a trailing slash: {@link #DOCBUILDER_NODE_URL_PROPERTY},
   *         else, outside a cluster, {@code exo.base.url}. In a cluster that URL
   *         can lead to another node than the one holding the assets, so a run
   *         fails when the property is not set rather than fail at random.
   */
  static String getDocBuilderBaseUrl(boolean cluster) {
    String base = System.getProperty(DOCBUILDER_NODE_URL_PROPERTY);
    if (StringUtils.isBlank(base)) {
      if (cluster) {
        throw new IllegalStateException("Property '" + DOCBUILDER_NODE_URL_PROPERTY + "' is not set, so the Document Server "
            + "cannot fetch the Document Builder script and assets from the node that holds them. In a cluster, set it on "
            + "each node to a URL the Document Server reaches that node at.");
      }
      base = System.getProperty("exo.base.url");
    }
    if (StringUtils.isBlank(base)) {
      throw new IllegalStateException("Neither '" + DOCBUILDER_NODE_URL_PROPERTY + "' nor 'exo.base.url' is configured, so "
          + "the Document Server cannot fetch the Document Builder script and assets. Set one to a URL the Document Server "
          + "can reach.");
    }
    base = base.trim();
    return base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
  }

  /**
   * @return whether the platform runs as a cluster
   */
  protected boolean isCluster() {
    return ExoContainer.hasProfile("cluster");
  }

  /**
   * Stages a byte asset in the in-memory registry under a fresh unguessable key
   * and returns that key. Package-visible for the Document Builder path only.
   */
  protected String stageDocBuilderAsset(byte[] data, String mimeType, long expiresAt) {
    String key = "bldr_" + UUID.randomUUID().toString().replace("-", "");
    docBuilderAssets.put(key, new StagedAsset(data, mimeType, expiresAt));
    return key;
  }

  private String docBuilderAssetUrl(String base, String rest, String userId, String key) {
    return Config.contentUrl(base + "/" + rest, userId, key);
  }

  /**
   * Signs a download token whose {@code payload.key} claim equals the given
   * key, so {@link #validateToken(String, String, DocumentServerOperation)}
   * accepts it as a {@link DocumentServerOperation#DOWNLOAD} of that key until
   * the staged asset expires.
   */
  private String signKeyToken(String key, long expiresAt) {
    return documentServerTokens.sign(Map.of("payload", Map.of("key", key)),
                                     DocumentServerOperation.DOWNLOAD,
                                     new Date(expiresAt));
  }

  private static String mimeForAsset(String name) {
    String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
    if (n.endsWith(".png")) {
      return "image/png";
    }
    if (n.endsWith(".jpg") || n.endsWith(".jpeg")) {
      return "image/jpeg";
    }
    if (n.endsWith(".gif")) {
      return "image/gif";
    }
    if (n.endsWith(".docx")) {
      return "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    }
    if (n.endsWith(".xlsx")) {
      return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    }
    if (n.endsWith(".pptx")) {
      return "application/vnd.openxmlformats-officedocument.presentationml.presentation";
    }
    return "application/octet-stream";
  }

  /**
   * POSTs the docbuilder command and downloads the produced file. The request is
   * signed exactly like {@link #convertNodeContent} (JWT over the request body,
   * carried both as the {@code token} field and the {@code Authorization} header).
   */
  byte[] postDocBuilder(String scriptUrl, String outputName) {
    HttpURLConnection connection = null;
    try {
      Map<String, Object> claims = new LinkedHashMap<>();
      claims.put("async", false);
      claims.put("url", scriptUrl);
      String token = documentServerTokens.sign(claims, DocumentServerOperation.DOCBUILDER);
      JSONObject body = new JSONObject(claims);
      body.put("token", token);
      byte[] postDataBytes = body.toString().getBytes(StandardCharsets.UTF_8);

      URL url = new URL(docbuilderUrl);
      connection = (HttpURLConnection) url.openConnection();
      connection.setRequestMethod("POST");
      connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
      connection.setRequestProperty("Content-Length", String.valueOf(postDataBytes.length));
      connection.setRequestProperty(AUTHORIZATION_HEADER, BEARER_PREFIX + token);
      connection.setDoOutput(true);
      connection.setDoInput(true);
      try (OutputStream outputStream = connection.getOutputStream()) {
        outputStream.write(postDataBytes);
      }
      String response;
      try (InputStream in = new BufferedInputStream(connection.getInputStream())) {
        response = IOUtils.toString(in, "UTF-8");
      }
      if (LOG.isDebugEnabled()) {
        LOG.debug("Document Builder responded: {}", response);
      }
      JSONObject responseJson = new JSONObject(response);
      if (responseJson.has("error")) {
        throw new IllegalStateException(docBuilderErrorMessage(responseJson));
      }
      if (responseJson.has("urls")) {
        JSONObject urls = responseJson.getJSONObject("urls");
        if (urls.length() > 0) {
          String fileUrl = null;
          if (outputName != null && urls.has(outputName)) {
            fileUrl = urls.getString(outputName);
          } else {
            fileUrl = urls.getString(urls.keys().next());
          }
          return downloadConvertedFile(fileUrl);
        }
      }
      LOG.warn("The Document Server produced no output file from the Document Builder script. Raw response: {}", response);
      throw new IllegalStateException(DOCBUILDER_FAILED_MSG);
    } catch (IllegalStateException e) {
      throw e;
    } catch (Exception e) {
      LOG.warn("Error running the Document Builder", e);
      throw new IllegalStateException(DOCBUILDER_FAILED_MSG);
    } finally {
      if (connection != null) {
        connection.disconnect();
      }
    }
  }

  private static String docBuilderErrorMessage(JSONObject answer) {
    int errorCode = answer.optInt("error", NOT_AN_ERROR_CODE);
    if (errorCode == NOT_AN_ERROR_CODE) {
      LOG.warn("The Document Server answered the Document Builder script with an error that is not a code. Raw response: {}",
               answer);
      return DOCBUILDER_FAILED_MSG;
    }
    String code = String.valueOf(errorCode);
    String detail;
    switch (code) {
      case "-8":
        detail = "invalid or missing token (JWT). Check the Document Server secret configuration.";
        break;
      case "-7":
        detail = "error reading the request.";
        break;
      case "-6":
        detail = "error while accessing the document builder database.";
        break;
      case "-5":
        detail = "incorrect password / unsupported encrypted document.";
        break;
      case "-4":
        detail = "error while downloading a referenced file (the script, the source document or an image). "
            + "Verify the asset URLs are reachable from the Document Server.";
        break;
      case "-3":
        detail = "conversion error while building the document.";
        break;
      case "-2":
        detail = "conversion timeout.";
        break;
      case "-1":
        detail = "unknown Document Builder error.";
        break;
      default:
        detail = "error code " + code + ".";
        break;
    }
    return "The Document Server rejected the Document Builder script: " + detail;
  }

  @Override
  public void saveNewVersion(Node node, byte[] content, String userId) throws RepositoryException {
    if (content == null || content.length == 0) {
      throw new IllegalArgumentException("The new document content is empty; the existing version is left unchanged.");
    }
    // node.save() below fires a JCR SessionAction that triggers OnlyOffice's own
    // DocumentUpdateActivityListener on THIS thread. That handler calls node(...) ->
    // sessionProviders.getSessionProvider(null), which returns null on an MCP tool
    // thread (no editor session / no thread-bound SessionProvider), so it NPEs and
    // aborts the whole modify (edit_document / edit_spreadsheet / edit_presentation
    // with a document_id). The MCP tool reads/writes through its own private user
    // SessionProvider and never binds one to the thread-local SessionProviderService,
    // so bind a provider here (only if the thread has none) for the duration of the
    // save, and remove it afterwards so we don't leak it onto a pooled thread.
    SessionProvider previousProvider = sessionProviders.getSessionProvider(null);
    boolean providerBound = false;
    if (previousProvider == null) {
      sessionProviders.setSessionProvider(null, SessionProvider.createSystemProvider());
      providerBound = true;
    }
    try {
      // A versionable document is left checked-in once a version exists (e.g. after a
      // previous edit): its subtree is then read-only, so the new bytes must be written
      // to a checked-out node, otherwise the live/current content stays on the prior
      // version. Mirror the editor save-back path (see download()), which checks the
      // node out before updating jcr:data.
      checkout(node);
      Node data = nodeContent(node);
      data.setProperty(NodetypeConstant.JCR_DATA, new ByteArrayInputStream(content));
      data.setProperty("jcr:lastModified", Calendar.getInstance());
      if (node.canAddMixin("exo:modify")) {
        node.addMixin("exo:modify");
      }
      if (userId != null && node.isNodeType("exo:modify")) {
        node.setProperty("exo:lastModifier", userId);
        node.setProperty("exo:dateModified", Calendar.getInstance());
      }
      node.save();
      // Evict any cached editor Config for this node so the next open mints a fresh
      // document key. The editor caches a Config (with its document key) per docId, and
      // the Document Server caches document content BY that key; an external write here
      // (edit_document / edit_spreadsheet / edit_presentation on an existing doc) never
      // invalidates that cache, so reopening the doc would show the pre-edit copy from
      // the DS while JCR + version history already have the new content. Drop the cached
      // configs (same eviction used in getEditor when a stale key is detected) to force a
      // new key -> DS re-fetch -> the editor shows the just-written content.
      // node.save() above already closed them (observeContentWrites runs on this thread
      // after the commit): this eviction finds active configs only when that listener failed.
      try {
        String docId = node.getUUID();
        Map<String, Config> activeConfigs = cachedEditorConfigStorage.getActiveConfigsByDocId(docId);
        if (activeConfigs != null) {
          for (Config cfg : activeConfigs.values()) {
            cachedEditorConfigStorage.deleteConfig(List.of(cfg.getDocument().getKey(), cfg.getDocId()), cfg);
          }
        }
      } catch (Exception e) {
        LOG.warn("Could not evict the cached editor config for node {} after a Document Builder edit: {}",
                 node.getPath(),
                 e.getMessage());
      }
      try {
        // VersionHistoryUtils.createVersion() only snapshots the current live content
        // into a new base (current) version when the node is already checked out
        // (checkin + checkout); on a checked-in node it performs a bare checkout and
        // creates NO version, leaving the displayed content on the previous version.
        // Ensure the node is checked out first, exactly like the editor save-back path
        // (download(): "if (checkout(node)) VersionHistoryUtils.createVersion(node)").
        checkout(node);
        VersionHistoryUtils.createVersion(node);
      } catch (Exception e) {
        // Versioning is best-effort: the new content is already saved on the node.
        LOG.warn("Could not create a version for node {} after a Document Builder edit: {}",
                 node.getPath(),
                 e.getMessage());
      }
    } finally {
      if (providerBound) {
        sessionProviders.removeSessionProvider(null);
      }
    }
  }

  /**
   * A short-lived, single-use asset staged in-memory to be fetched by the
   * Document Server during a Document Builder run.
   */
  protected static final class StagedAsset {

    private final byte[] data;

    private final String mimeType;

    private final long   expiresAt;

    protected StagedAsset(byte[] data, String mimeType, long expiresAt) {
      this.data = data;
      this.mimeType = mimeType;
      this.expiresAt = expiresAt;
    }
  }

  protected Config createConfigForConversion(String userId, Node node) throws OnlyofficeEditorException, RepositoryException {
    User user = getUser(userId);

    String fileType = fileType(node);
    String docType = documentType(fileType);
    String workspace = jcrService.getCurrentRepository().getConfiguration().getDefaultWorkspaceName();
    Config.Builder builder = Config.editor(documentserverUrl, docType, workspace, node.getPath(), node.getUUID());
    builder.owner(userId);
    builder.fileType(fileType);
    builder.uploaded(nodeCreated(node));
    builder.displayPath(getDisplayPath(node, userId));
    builder.comment(nodeComment(node));
    builder.drive(getDrive(node));
    builder.mode(null);
    builder.renameAllowed(canRenameDocument(node));
    builder.isActivity(ActivityTypeUtils.getActivityId(node) != null);
    try {
      builder.folder(node.getParent().getName());
    } catch (AccessDeniedException e) {
      // TODO Current user has no permissions to read the document parent
      // - it can be an usecase of shared file.
      // As folder is a text used for "Location" in document info in
      // Onlyoffice, we could guess something like "John Anthony's document"
      // or "Product Team document" for sharing from personal docs and a
      // space respectively.
      String owner;
      try {
        owner = node.getProperty("exo:owner").getString();
      } catch (PathNotFoundException oe) {
        owner = "?";
      }
      LOG.warn("Cannot read document parent node: "
                   + nodePath(workspace, node.getPath() + ". Owner: " + owner + ". Error: " + e.getMessage()));
      builder.folder(EMPTY_TEXT); // can be empty for Onlyoffice, will
      // mean a root folder
    }
    builder.lang(getUserLanguage(userId));
    builder.title(nodeTitle(node));
    builder.userId(user.getUserName());
    builder.userName(user.getDisplayName());
    builder.lastModifier(getLastModifier(node));
    builder.lastModified(getLastModified(node));
    String key = generateId(workspace, node.getPath()).toString();

    builder.key(key);
    String platformUrl = System.getProperty("exo.base.url");

    // REST URL for file and callback URLs fill be generated respectively
    // the platform URL and actual user
    builder.generateUrls(new StringBuilder(platformUrl).append('/')
                                                       .append(PortalContainer.getCurrentRestContextName())
                                                       .toString());
    // editor page URL
    builder.editorUrl(new StringBuilder(platformUrl).append(editorURLPath(node.getUUID())).toString());
    builder.explorerUri("");
    // ECMS explorer page URL
    String ecmsPageLink = explorerLink(node.getPath());
    builder.secret(documentserverSecret);

    Config config = builder.build();
    // A conversion is not an editing session: saved closed, the config stays
    // resolvable by its key for the Document Server's content fetch, is never
    // an active config of the document that an editor joins, and is purged
    // after the closed configs retention.
    config.closed();

    // mapping by unique file key for updateDocument()
    cachedEditorConfigStorage.saveConfig(List.of(key,node.getUUID()),config,true);
    return config;
  }

}
