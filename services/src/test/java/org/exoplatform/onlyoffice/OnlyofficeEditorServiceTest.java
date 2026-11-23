package org.exoplatform.onlyoffice;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import javax.jcr.Node;
import javax.jcr.Session;

import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.ArrayUtils;
import org.junit.Test;
import org.mockito.Mockito;

import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.commons.testing.BaseCommonsTestCase;
import org.exoplatform.component.test.ConfigurationUnit;
import org.exoplatform.component.test.ConfiguredBy;
import org.exoplatform.component.test.ContainerScope;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.container.ExoContainer;
import org.exoplatform.documents.service.RecycleBinService;
import org.exoplatform.onlyoffice.jpa.EditorConfigDAO;
import org.exoplatform.onlyoffice.constant.DocumentServerOperation;
import org.exoplatform.onlyoffice.jpa.storage.impl.RDBMSEditorConfigStorageImpl;
import org.exoplatform.services.cms.documents.DocumentService;
import org.exoplatform.services.cms.drives.DriveData;
import org.exoplatform.services.cms.drives.ManageDriveService;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.ext.ActivityTypeUtils;
import org.exoplatform.services.jcr.ext.app.SessionProviderService;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.jcr.impl.core.NodeImpl;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.IdentityConstants;
import org.exoplatform.services.security.IdentityRegistry;
import org.exoplatform.services.security.MembershipEntry;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

@ConfiguredBy({
  @ConfigurationUnit(scope = ContainerScope.PORTAL, path = "conf/test/exo-onlyoffice-editor-services-test-configuration.xml")
})
public class OnlyofficeEditorServiceTest extends BaseCommonsTestCase {

  private static final String           USER_FULL_NAME = "John Anthony";

  private static final String           USER_USERNAME  = "john";

  /** A user who manages the space a member deleted a document of. */
  private static final String           SPACE_MANAGER  = "mary";

  /** The workspace the trash home is in. */
  private static final String           TRASH_WORKSPACE = "collaboration";

  /** A workspace the trash home is not in. */
  private static final String           OTHER_WORKSPACE = "portal-test";

  /** The Constant LOG. */
  protected static final Log        LOG        = ExoLogger.getLogger(OnlyofficeEditorServiceTest.class);

  /** The Constant SECRET_KEY. */
  protected static final String     SECRET_KEY = "1fRW5pBZu3UIBEdebbpDpKJ4hwExSQoSe97tw8gyYNhqnM1biHb";

  protected OnlyofficeEditorService editorService;

  protected SessionProviderService  sessionProviderService;

  protected Session                 session;

  protected ManageDriveService      driveService;

  protected OnlyofficeEditorServiceImpl onlyofficeEditorService;

  protected DocumentService             documentService;

  /**
   * Before class.
   */
  @Override
  public void beforeClass() {
    super.beforeClass();
    ExoContainerContext.setCurrentContainer(container);
    this.editorService = getContainer().getComponentInstanceOfType(OnlyofficeEditorService.class);
    this.onlyofficeEditorService = getContainer().getComponentInstanceOfType(OnlyofficeEditorServiceImpl.class);
    this.sessionProviderService = getContainer().getComponentInstanceOfType(SessionProviderService.class);
    this.driveService = getContainer().getComponentInstanceOfType(ManageDriveService.class);
    this.documentService = getContainer().getComponentInstanceOfType(DocumentService.class);
  }
  /**
   * Test get Drive
   */


  @Test
  public void testGetDrive() throws Exception {
    //Given
    Node node = Mockito.mock(Node.class);
    Space space = Mockito.mock(Space.class);
    driveService.addDrive(".spaces.test", "collaboration", "*:/spaces/test",
                 "/Groups/spaces/test/Documents", "admin-view, List, Icons", "", true, true, true, true, "nt:folder", "*");
    DriveData driveData = driveService.getDriveByName(".spaces.test");
    space.setPrettyName("test");
    SpaceService spaceService = Mockito.mock(SpaceService.class);
    Mockito.when(node.getPath()).thenReturn("/Groups/spaces/test/Documents/test.docx");
    Mockito.when(spaceService.getSpaceByPrettyName(any())).thenReturn(space);

    // When
    String driveName = onlyofficeEditorService.getDrive(node);

    //Then
    assertNotNull(driveName);
  }
  /**
   * Test add file preferences
   */
  @Test
  public void testAddFilePreferences() throws Exception {
    // Given
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    String[] initialMixinNodeTypes = ((NodeImpl) node).getMixinTypeNames();
    Boolean nodePreference = node.hasNode("eoo:preferences");

    // When
    editorService.addFilePreferences(node, USER_USERNAME, "path");

    // Then
    assertFalse(ArrayUtils.contains(initialMixinNodeTypes, "eoo:onlyofficeFile"));
    assertFalse(nodePreference);

    String[] newMixinNodeTypes = ((NodeImpl) node).getMixinTypeNames();
    assertTrue(ArrayUtils.contains(newMixinNodeTypes, "eoo:onlyofficeFile"));
    assertTrue(node.hasNode("eoo:preferences"));
    assertTrue(node.getNode("eoo:preferences").hasNode(USER_USERNAME));
    assertTrue(node.getNode("eoo:preferences").getNode(USER_USERNAME).hasProperty("path"));
    assertEquals(node.getNode("eoo:preferences").getNode(USER_USERNAME).getProperty("path").getValue().getString(), "path");
    node.remove();
  }

  /**
   * Gives the user the rights an editor of the document holds, which a rename
   * needs on the document itself.
   */
  protected void grantEditRights(NodeImpl node) throws Exception {
    node.setPermission(USER_USERNAME,
                       new String[] { PermissionType.READ, PermissionType.ADD_NODE, PermissionType.SET_PROPERTY,
                           PermissionType.REMOVE });
    node.save();
  }

  /* create document */
  protected NodeImpl createDocument(String title, String type, String data, Boolean createAtRoot) throws Exception {
    startSessionAs("root");
    NodeImpl rootNode = (NodeImpl) session.getRootNode();
    rootNode.setPermission(USER_USERNAME, new String[] { PermissionType.ADD_NODE, PermissionType.SET_PROPERTY });

    NodeImpl node = createAtRoot ? (NodeImpl) rootNode.addNode(title, type)
                                 : (NodeImpl) rootNode.addNode("Users", "nt:folder").addNode(title, type);
    node.addMixin("exo:privilegeable");
    node.addMixin("exo:activityInfo");
    node.addMixin("exo:datetime");
    node.addMixin("exo:modify");
    node.addMixin("exo:sortable");
    node.setProperty("exo:activityId", Calendar.getInstance());
    node.setProperty("exo:dateModified", Calendar.getInstance());
    node.setProperty("exo:lastModifier", USER_USERNAME);
    node.setProperty("exo:lastModifiedDate", Calendar.getInstance());
    if (type.equals("nt:file")) {
      Node contentNode = node.addNode("jcr:content", "nt:unstructured");
      contentNode.addMixin("exo:datetime");
      contentNode.setProperty("jcr:mimeType", "application/vnd.oasis.opendocument.text");
      contentNode.setProperty("jcr:lastModified", Calendar.getInstance());
      contentNode.setProperty("jcr:data", data);
      contentNode.setProperty("exo:dateCreated", Calendar.getInstance());
      contentNode.setProperty("exo:dateModified", Calendar.getInstance());
    }
    node.addMixin("mix:referenceable");
    node.addMixin("mix:versionable");

    rootNode.getSession().save();
    return node;
  }

  /**
   * Test add listener
   */
  @Test
  public void testCallListenerOnCreateWhenAddingListener() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    AtomicBoolean onCreateCalled = new AtomicBoolean(false);
    OnlyofficeEditorListener listener = new OnlyofficeEditorListener() {
      @Override
      public void onCreate(DocumentStatus status) {
        onCreateCalled.set(true);
      }

      @Override
      public void onGet(DocumentStatus status) {

      }

      @Override
      public void onJoined(DocumentStatus status) {

      }

      @Override
      public void onLeaved(DocumentStatus status) {

      }

      @Override
      public void onSaved(DocumentStatus status) {

      }

      @Override
      public void onError(DocumentStatus status) {

      }

    };
    editorService.addListener(listener);

    // When
    editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);

    // Then
    assertTrue(onCreateCalled.get());
    node.remove();
  }

  protected void startSessionAs(String user) throws Exception {
    HashSet<MembershipEntry> memberships = new HashSet<MembershipEntry>();
    memberships.add(new MembershipEntry("/platform/administrators"));
    Identity identity = new Identity(user, memberships);
    ConversationState state = new ConversationState(identity);
    state.setAttribute(ConversationState.SUBJECT, identity.getSubject());
    ConversationState.setCurrent(state);
    SessionProvider provider = new SessionProvider(state);
    sessionProviderService.setSessionProvider(null, provider);
    SessionProvider systemSessionProvider = SessionProviderService.getSystemSessionProvider();
    session = systemSessionProvider.getSession("portal-test", SessionProviderService.getRepository());
  }

  protected void startAnonymousSession() {
    ConversationState.setCurrent(new ConversationState(new Identity(IdentityConstants.ANONIM)));
    sessionProviderService.setSessionProvider(null, SessionProvider.createAnonimProvider());
  }

  /**
   * Test remove listener
   */
  @Test
  public void testCallListenerOnCreateWhenRemovingListener() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    AtomicBoolean onCreateCalled = new AtomicBoolean(false);

    OnlyofficeEditorListener listener = new OnlyofficeEditorListener() {
      @Override
      public void onCreate(DocumentStatus status) {
        onCreateCalled.set(true);
      }

      @Override
      public void onGet(DocumentStatus status) {

      }

      @Override
      public void onJoined(DocumentStatus status) {

      }

      @Override
      public void onLeaved(DocumentStatus status) {

      }

      @Override
      public void onSaved(DocumentStatus status) {

      }

      @Override
      public void onError(DocumentStatus status) {

      }
    };
    editorService.addListener(listener);
    editorService.removeListener(listener);

    // When
    editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);

    // Then
    assertFalse(onCreateCalled.get());
    node.remove();
  }

  /**
   * Test create document when drive data not null User's documents
   */
  @Test
  public void testCreateDocumentWhenUserDataNotNull() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", false);

    // When
    editorService.addFilePreferences(node, USER_USERNAME, node.getPath());
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);

    // Then
    String docId = node.getUUID();
    String editorURL = "http://127.0.0.1:8080/portal/classic/oeditor?docId=" + docId;
    assertNotNull(config);
    assertTrue(node.getPath().startsWith("/Users"));
    assertTrue(config.getPath().endsWith("/Test Document.docx"));
    assertTrue(config.isCreated());
    assertFalse(config.isClosing());
    assertFalse(config.isOpen());
    assertFalse(config.isClosed());
    assertNull(config.getError());
    assertEquals(docId, config.getDocId());
    assertEquals(editorURL, config.getEditorUrl());

    assertNotNull(config.getDocument());
    assertEquals("Test Document.docx", config.getDocument().getTitle());
    assertEquals("docx", config.getDocument().getFileType());

    assertNotNull(config.getEditorConfig());
    assertNotNull(config.getEditorConfig().getUser());
    node.remove();
  }

  /**
   * Test create editor for incorrect file
   */
  @Test
  public void testCreateEditorIncorrectFile() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:base", "testContent", true);
    try {
      editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    } catch (OnlyofficeEditorException e) {
      // Ok
      node.remove();
      return;
    }
    // Fail if the exception wasn't thrown
    fail();
  }

  /**
   * Test create editor Copy editor for this user from another entry in the
   * configs
   */
  @Test
  public void testCreateEditorWhenCopyEditorForUserFromAnotherEntry() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);

    // When

    Config config = editorService.createEditor("http", "127.0.0.1", 8080, "root", null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);

    // Then
    String docId = node.getUUID();
    String editorURL = "http://127.0.0.1:8080/portal/classic/oeditor?docId=" + docId;
    assertNotNull(config);

    assertTrue(config.isCreated());
    assertFalse(config.isClosing());
    assertFalse(config.isOpen());
    assertFalse(config.isClosed());
    assertNull(config.getError());
    assertEquals(docId, config.getDocId());
    assertEquals(editorURL, config.getEditorUrl());
    assertEquals("/Test Document.docx", config.getPath());
    assertNotNull(config.getDocument());
    assertEquals("Test Document.docx", config.getDocument().getTitle());
    assertEquals("docx", config.getDocument().getFileType());
    assertNotNull(config.getEditorConfig());
    assertNotNull(config.getEditorConfig().getUser());
    node.remove();
  }

  /**
   * Test create new editor config and document key
   */
  @Test
  public void testCreateNewEditorConfigAndDocumentKey() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = session.getRootNode().addNode("Test Document.docx", "nt:file");
    node.addMixin("mix:referenceable");
    Node contentNode = node.addNode("jcr:content", "nt:unstructured");
    contentNode.setProperty("jcr:mimeType", "application/vnd.oasis.opendocument.text");
    contentNode.setProperty("jcr:lastModified", Calendar.getInstance());
    contentNode.setProperty("jcr:data", "testContent");
    session.save();

    String docId = node.getUUID();
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, docId, OnlyofficeEditorService.EDIT_MODE);
    String editorURL = "http://127.0.0.1:8080/portal/classic/oeditor?docId=" + docId;

    assertNotNull(config);

    assertTrue(config.isCreated());
    assertFalse(config.isClosing());
    assertFalse(config.isOpen());
    assertFalse(config.isClosed());
    assertNull(config.getError());
    assertEquals(docId, config.getDocId());
    assertEquals(editorURL, config.getEditorUrl());
    assertEquals("/Test Document.docx", config.getPath());

    assertNotNull(config.getDocument());
    assertEquals("Test Document.docx", config.getDocument().getTitle());
    assertEquals("docx", config.getDocument().getFileType());

    assertNotNull(config.getEditorConfig());
    assertNotNull(config.getEditorConfig().getUser());
    node.remove();
    session.save();
  }

  /**
   * Test download version
   * Add comment to the FileActivity with current file
   */
  @Test
  public void testDownloadVersionToJcrNodeAndAddingCommentToCurrentFile() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    ActivityTypeUtils.attachActivityId(node, "activityId");

    // When
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    editorService.downloadVersion(USER_USERNAME, config.getDocument().getKey(), false, false, "comment", null);

    // Then
    node = editorService.getDocumentById(config.getWorkspace(), config.getDocId());
    String[] newMixinNodeTypes = ((NodeImpl) node).getMixinTypeNames();
    assertTrue(ArrayUtils.contains(newMixinNodeTypes, "eoo:onlyofficeFile"));
    assertTrue(node.hasProperty("eoo:commentId"));
    assertEquals("", node.getProperty("eoo:commentId").getValue().getString());
    assertTrue(node.hasProperty("exo:lastModifiedDate"));
    assertNotNull(node.getProperty("exo:lastModifiedDate").getValue().getString());
    assertTrue(node.hasProperty("exo:lastModifier"));
    assertEquals(USER_USERNAME, node.getProperty("exo:lastModifier").getValue().getString());
    assertNotSame(config.getEditorConfig().getUser().lastSaved.toString(), "0");
    node.remove();
  }

  /**
   * Test download version when contentUrl not null
   */
  @Test
  public void testDownloadVersionWhenContentUrlNotNull() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);

    // When
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    editorService.downloadVersion(USER_USERNAME, config.getDocument().getKey(), false, false, "comment", config.getEditorUrl());

    // Then
    Config result = editorService.getEditorByKey(USER_USERNAME,config.getDocument().getKey());
    assertNotSame(result.getEditorConfig().getUser().lastSaved.toString(), "0");
    node.remove();
  }

  /**
   * Test get content
   */
  @Test
  public void testGetContent() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);

    // When
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    DocumentContent documentContent = editorService.getContent(USER_USERNAME, config.getDocument().getKey());

    // Then
    assertNotNull(documentContent);
    String content = IOUtils.toString(documentContent.getData(), "UTF-8");
    assertEquals("testContent", content);
    assertEquals("application/vnd.oasis.opendocument.text", documentContent.getType());
    node.remove();
  }

  /**
   * The content is served only for the document key of a config: another key
   * than the config's own is answered as an unknown key, for an editor's
   * config and for a viewer's.
   */
  @Test
  public void testGetContentIsServedOnlyForTheDocumentKey() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    Node viewed = createDocument("Viewed Document.docx", "nt:file", "viewedContent", true);

    // When
    Config editor = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    Config viewer = editorService.createViewer("http", "127.0.0.1", 8080, USER_USERNAME, null, viewed.getUUID());

    // Then
    try {
      onlyofficeEditorService.cachedEditorConfigStorage.getConfigsByDocId(node.getUUID());
      assertNotNull(onlyofficeEditorService.cachedEditorConfigStorage.getConfigsByKey(node.getUUID()));
      assertNotNull(onlyofficeEditorService.cachedEditorConfigStorage.getConfigsByKey(node.getUUID()).get(USER_USERNAME));
      assertNotNull(viewerCacheOf(viewed.getUUID()).get(USER_USERNAME));
      assertEquals("testContent", IOUtils.toString(editorService.getContent(USER_USERNAME, editor.getDocument().getKey()).getData(), "UTF-8"));
      assertEquals("viewedContent", IOUtils.toString(editorService.getContent(USER_USERNAME, viewer.getDocument().getKey()).getData(), "UTF-8"));
      for (String documentId : new String[] { node.getUUID(), viewed.getUUID() }) {
        try {
          editorService.getContent(USER_USERNAME, documentId);
          fail("Content served for the key " + documentId);
        } catch (BadParameterException e) {
          assertEquals("File key not found " + documentId, e.getMessage());
        }
      }
    } finally {
      node.remove();
      viewed.remove();
    }
  }

  /**
   * Test get content when file key not found
   */
  @Test
  public void testGetContentWhenFileKeyNotFound() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);

    // When

    try {
      editorService.getContent(USER_USERNAME, "key");
      fail();
    } catch (BadParameterException e) {
      assertTrue(e instanceof BadParameterException);
    } finally {
      node.remove();
    }
  }

  /**
   * Test get content when user editor not found
   */
  @Test
  public void testGetContentWhenUserEditorNotFound() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);

    // When

    try {
      editorService.getContent("Thomas", config.getDocument().getKey());
      fail();
    } catch (BadParameterException e) {
      assertTrue(e instanceof BadParameterException);
    } finally {
      node.remove();
    }
  }

  /**
   * Test get document with workspace and path
   */
  @Test
  public void testGetDocument() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);

    // When
    Node nodeDocument = editorService.getDocument(null, node.getPath());

    // Then
    assertNotNull(nodeDocument);
    assertEquals(nodeDocument.getName(), "Test Document.docx");
    assertEquals(nodeDocument.getPrimaryNodeType().getName(), "nt:file");
    node.remove();
  }

  /**
   * Test get document by id when document exists with workspace and ID
   */
  @Test
  public void testGetDocumentByIdWhenDocumentExists() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);

    // When
    Node nodeDocument = editorService.getDocumentById(null, node.getUUID());

    // Then
    assertNotNull(nodeDocument);
    assertEquals(nodeDocument.getName(), "Test Document.docx");
    assertEquals(nodeDocument.getPrimaryNodeType().getName(), "nt:file");
    node.remove();
  }

  /**
   * Test get document by id when wrong id
   */
  @Test
  public void testGetDocumentByIdWhenWrongId() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    try {
      editorService.getDocumentById(null, USER_USERNAME);
      fail();
    } catch (DocumentNotFoundException e) {
      assertTrue(e instanceof DocumentNotFoundException);
    } finally {
      node.remove();
    }
  }

  /**
   * Test get documentId
   */
  @Test
  public void testGetDocumentId() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);

    // When
    String documentId = editorService.getDocumentId(node);

    // Then
    assertNotNull(documentId);
    assertEquals(node.getUUID(), documentId);
    node.remove();
  }

  /**
   * Test get editor editor by key when no config
   */
  @Test
  public void testGetEditorByKeyWhenNoConfig() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);

    // When
    Config configTest = editorService.getEditorByKey(USER_USERNAME, null);

    // Then
    assertNull(configTest);
    node.remove();
  }

  /**
   * Test get editor link
   */
  @Test
  public void testGetEditorLink() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);

    // When
    String editorLink = editorService.getEditorLink(node, "http", "127.0.0.1", 8080);

    // Then
    String editorLinkTest = "http://127.0.0.1:8080/portal/classic/oeditor?docId=" + node.getUUID();
    assertNotNull(editorLink);
    assertEquals(editorLink, editorLinkTest);
    node.remove();
  }

  /**
   * Test get editor when editor exists
   */
  @Test
  public void testGetEditorWhenEditorAlreadyExists() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);

    // When
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    Config configTest = editorService.getEditor(USER_USERNAME, config.getWorkspace(), node.getPath());

    // Then
    assertNotNull(configTest);
    assertEquals(configTest, config);
    node.remove();
  }

  /**
   * Test get editor when no mix node "mix:referenceable"
   */
  @Test
  public void testGetEditorWhenNoMixNode() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);

    // When
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    node.removeMixin("mix:versionable");
    node.save();

    node.removeMixin("mix:referenceable");
    node.save();

    // Then
    Config configTest = editorService.getEditor(USER_USERNAME, config.getWorkspace(), node.getPath());
    assertNull(configTest);
    node.remove();
  }

  /**
   * Test get editor with true createCoEditing
   */
  @Test
  public void testGetEditorWithCreateCoEditing() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);

    // When
    editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);

    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    Config configTest = editorService.getEditor(USER_USERNAME, config.getWorkspace(), node.getPath());

    // Then
    assertNotNull(configTest);
    assertEquals(configTest, config);
    node.remove();
  }

  /**
   * Test get last modifier
   */
  @Test
  public void testGetLastModifier() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);

    // When
    Config editor = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    editorService.setLastModifier(editor.getDocument().getKey(), USER_USERNAME);

    // Then
    Config.Editor.User user = editorService.getLastModifier(editor.getDocument().getKey());
    assertNotNull(user);
    assertEquals(user.getName(), USER_FULL_NAME);
    assertNotSame(user.lastModified, "0");
    node.remove();
  }

  /**
   * Test get state
   */
  @Test
  public void testGetState() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);

    // When
    // already saved
    ChangeState changeStateTosaved = editorService.getState(USER_USERNAME, node.getUUID());
    // not saved
    Config editor = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    ChangeState changeStateToNotSaved = editorService.getState(USER_USERNAME, editor.getDocument().getKey());

    // Then
    assertTrue(changeStateTosaved.saved);
    assertFalse(changeStateToNotSaved.saved);
    node.remove();
  }

  /**
   * Test get state when user editor not found
   */
  @Test
  public void testGetStateWhenUserEditorNotFound() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    Config editor=editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);

    // When

    try {
      editorService.getState("Thomas", editor.getDocument().getKey());
      fail();
    } catch (BadParameterException e) {
      assertTrue(e instanceof BadParameterException);
    } finally {
      node.remove();
    }
  }

  /**
   * Test get user from exoCache with key and userId when configuration is null
   */
  @Test
  public void testGetUserWhenConfigIsNull() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);

    // When
    editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);

    // Then
    Config.Editor.User user = editorService.getUser("key", USER_USERNAME);
    assertNull(user);
    node.remove();
  }

  /**
   * Test get user from exoCache with key and userId
   */
  @Test
  public void testGetUserWithKeyAndUserId() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);

    // When
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);

    // Then
    Config.Editor.User user = editorService.getUser(config.getDocument().getKey(), USER_USERNAME);
    assertNotNull(user);
    assertEquals(user.getName(), USER_FULL_NAME);
    node.remove();
  }

  /**
   * Test initialise document by node
   */
  @Test
  public void testInitDocumentByNode() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);

    // When
    String initDocument = editorService.initDocument(node);

    // Then
    assertNotNull(initDocument);
    assertEquals(node.getUUID(), initDocument);
    node.remove();
  }

  /**
   * Test initialise document by workspace and path
   */
  @Test
  public void testInitDocumentByWorkspaceAndPath() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);

    // When
    String initDocument = editorService.initDocument(config.getWorkspace(), node.getPath());

    // Then
    assertNotNull(initDocument);
    assertEquals(node.getUUID(), initDocument);
    node.remove();
  }

  /**
   * Test is document mime supported
   */
  @Test
  public void testIsDocumentMimeSupported() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    assertTrue(editorService.isDocumentMimeSupported(node));
    node.getNode("jcr:content").setProperty("jcr:mimeType", "text/plain");
    session.save();
    assertFalse(editorService.isDocumentMimeSupported(node));
    Node unsctructuredNode = session.getRootNode().addNode("Test Document.docx", "nt:unstructured");
    session.save();
    assertTrue(editorService.isDocumentMimeSupported(unsctructuredNode));
    node.remove();
    unsctructuredNode.remove();
  }

  /**
   * Test is document mime supported when node is null
   */
  @Test
  public void testIsDocumentMimeSupportedWhenNullNode() throws Exception {

    // When
    Boolean isDocumentSupported = editorService.isDocumentMimeSupported(null);

    // Then
    assertFalse(isDocumentSupported);
  }

  /**
   * Test set last modifier
   */
  @Test
  public void testSetLastModifier() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);

    // When
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    editorService.setLastModifier(node.getUUID(), USER_USERNAME);

    // Then
    assertNotSame(config.getEditorConfig().getUser().lastModified.toString(), "0");
    node.remove();
  }

  /**
   * Test update Document fot status code 3 it's an error of saving in
   * Onlyoffice, we sync to remote editors list first
   */
  @Test
  public void testUpdateDocumentErrorSavingInOnlyOffice() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    DocumentStatus status = new DocumentStatus.Builder().status(3L)
                                                        .users(new String[] { USER_USERNAME })
                                                        .userId(USER_USERNAME)
                                                        .url("http://127.0.0.1:8080/editor/")
                                                        .key(config.getDocument().getKey())
                                                        .build();

    // When
    editorService.updateDocument(status);

    // Then
    assertNotNull(status.getConfig());
    assertNotNull(status.getConfig().getError());
    node.remove();
  }

  /**
   * Test update Document fot status code 3 Error without content URL
   */
  @Test
  public void testUpdateDocumentErrorWithoutContentUrl() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    DocumentStatus status = new DocumentStatus.Builder().status(3L)
                                                        .users(new String[] { USER_USERNAME })
                                                        .userId(USER_USERNAME)
                                                        .key(config.getDocument().getKey())
                                                        .build();

    // When
    editorService.updateDocument(status);

    // Then
    assertNotNull(status.getConfig());
    assertNotNull(status.getConfig().getError());
    assertEquals(status.getConfig().getError(), "Error in editor (0). No changes saved");
    node.remove();
  }

  /**
   * Test update Document for unknown status code
   */
  @Test
  public void testUpdateDocumentForUnknownCode() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    DocumentStatus status = new DocumentStatus.Builder().status(5L)
                                                        .users(new String[] { USER_USERNAME })
                                                        .userId(USER_USERNAME)
                                                        .saved(true)
                                                        .key(config.getDocument().getKey())
                                                        .build();

    // When
    editorService.updateDocument(status);

    // Then
    Node document = editorService.getDocumentById("portal-test", node.getUUID());
    assertNotNull(document);
    assertEquals(node.getUUID(), document.getUUID());
    assertEquals(node.getPath(), document.getPath());
    assertEquals(node.getPrimaryNodeType().getName(), document.getPrimaryNodeType().getName());
    node.remove();
  }

  /**
   * Test update Document for status code 0 Onlyoffice doesn't know about such
   * document
   */
  @Test
  public void testUpdateDocumentForUnknownDocument() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    DocumentStatus status = new DocumentStatus.Builder().status(0L)
                                                        .userId(USER_USERNAME)
                                                        .users(new String[] {})
                                                        .key(config.getDocument().getKey())
                                                        .build();

    // When
    try {
      editorService.updateDocument(status);
      fail();
    } catch (OnlyofficeEditorException e) {
      assertTrue(e instanceof OnlyofficeEditorException);
    } finally {
      node.remove();
    }
  }

  /**
   * Test update Document for unknown file key
   */
  @Test
  public void testUpdateDocumentForUnknownFileKey() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    DocumentStatus status = new DocumentStatus.Builder().status(5L)
                                                        .users(new String[] { USER_USERNAME })
                                                        .userId(USER_USERNAME)
                                                        .saved(true)
                                                        .key("key")
                                                        .build();

    // When
    try {
      editorService.updateDocument(status);
      fail();
    } catch (BadParameterException e) {
      assertTrue(e instanceof BadParameterException);
    } finally {
      node.remove();
    }
  }

  /**
   * Test update Document for unknown user
   */
  @Test
  public void testUpdateDocumentForUnknownUser() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    DocumentStatus status = new DocumentStatus.Builder().status(5L)
                                                        .users(new String[] { "Thomas" })
                                                        .userId("Thomas")
                                                        .saved(true)
                                                        .key(config.getDocument().getKey())
                                                        .build();

    // When
    try {
      editorService.updateDocument(status);
      fail();
    } catch (BadParameterException e) {
      assertTrue(e instanceof BadParameterException);
    } finally {
      node.remove();
    }
  }

  /**
   * Test update Document for status code 6 Forcedsave done, save the version
   * with its URL
   */
  @Test
  public void testUpdateDocumentForceSaveDone() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    DocumentStatus status = new DocumentStatus.Builder().status(6L)
                                                        .users(new String[] { USER_USERNAME })
                                                        .userId(USER_USERNAME)
                                                        .saved(true)
                                                        .key(config.getDocument().getKey())
                                                        .build();

    // When
    editorService.updateDocument(status);

    // Then
    Node document = editorService.getDocumentById("portal-test", node.getUUID());
    assertNotNull(status.getConfig());
    assertNotSame(config.getEditorConfig().getUser().getLastSaved(), 0);
    assertNotNull(document);
    assertEquals(node.getUUID(), document.getUUID());
    assertEquals(node.getPath(), document.getPath());
    assertEquals(node.getPrimaryNodeType().getName(), document.getPrimaryNodeType().getName());
    node.remove();
  }

  /**
   * Test update Document fot status code 2 download if there were modifications
   * after the last saving
   */
  @Test
  public void testUpdateDocumentIfThereWereModificationAfterSaving() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    DocumentStatus status = new DocumentStatus.Builder().status(2L)
                                                        .users(new String[] { USER_USERNAME })
                                                        .userId(USER_USERNAME)
                                                        .key(config.getDocument().getKey())
                                                        .build();
    String documentKey = config.getDocument().getKey();

    // When
    editorService.setLastModifier(config.getDocument().getKey(), USER_USERNAME);
    editorService.updateDocument(status);

    // Then
    Config retainedConfig = editorService.getEditorByKey(USER_USERNAME, documentKey);
    assertNotNull(retainedConfig);
    assertTrue(retainedConfig.isClosed());
    assertFalse(retainedConfig.isOpen());
    node.remove();
  }

  /**
   * Test update Document fot status code 3 "Error in editor. Document still in
   * editing state.
   */
  @Test
  public void testUpdateDocumentWhenDocumentStillInEditing() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    Config configTest = editorService.createEditor("http", "127.0.0.1", 8080, "root", null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    DocumentStatus status = new DocumentStatus.Builder().status(3L)
                                                        .users(new String[] { USER_USERNAME })
                                                        .userId(USER_USERNAME)
                                                        .key(config.getDocument().getKey())
                                                        .build();

    // When
    editorService.updateDocument(status);

    // Then
    assertNotNull(status.getConfig());
    assertNotNull(status.getConfig().getError());
    assertEquals(status.getConfig().getError(), "Error in editor. Document still in editing state");
    node.remove();
  }

  /**
   * Test update Document for status code 7 Received Onlyoffice error
   */
  @Test
  public void testUpdateDocumentWhileErrorInForceSaving() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    DocumentStatus status = new DocumentStatus.Builder().status(7L)
                                                        .users(new String[] { USER_USERNAME })
                                                        .userId(USER_USERNAME)
                                                        .saved(true)
                                                        .key(config.getDocument().getKey())
                                                        .build();

    // When
    editorService.updateDocument(status);

    // Then
    Node document = editorService.getDocumentById("portal-test", node.getUUID());
    assertNotNull(document);
    assertEquals(node.getUUID(), document.getUUID());
    assertEquals(node.getPath(), document.getPath());
    assertEquals(node.getPrimaryNodeType().getName(), document.getPrimaryNodeType().getName());
    node.remove();
  }

  /**
   * Test update Document for status code 6 Forcedsave done, save the version
   * with its URL and save link
   */
  @Test
  public void testUpdateDocumentWithSaveLink() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    DocumentStatus status = new DocumentStatus.Builder().status(6L)
                                                        .users(new String[] { USER_USERNAME })
                                                        .userId(USER_USERNAME)
                                                        .saved(false)
                                                        .url("http://127.0.0.1:8080/editor/")
                                                        .key(config.getDocument().getKey())
                                                        .build();
    String key = config.getDocument().getKey();
    // When
    editorService.updateDocument(status);

    // Then
    Config configAfterAction = editorService.getEditorByKey(USER_USERNAME, key);
    assertNotNull(status.getConfig());
    assertNotSame(configAfterAction.getEditorConfig().getUser().getLinkSaved(), 0);
    assertNotNull(configAfterAction.getEditorConfig().getUser().getDownloadLink());
    node.remove();
  }

  /**
   * Test update title for not root node
   */
  @Test
  public void testUpdateTitle() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    NodeImpl node = createDocument("Test Document.docx", "nt:file", "testContent", false);
    grantEditRights(node);

    // When
    editorService.updateTitle("portal-test", node.getUUID(), "TestDocumentMary.docx", USER_USERNAME);

    // Then
    assertFalse(node.getParent().hasNode("Test Document.docx"));
    assertTrue(node.getParent().hasNode("TestDocumentMary.docx"));
    node.remove();
  }

  /**
   * Test update title for root node
   */
  @Test
  public void testUpdateTitleRootNode() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    NodeImpl node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    grantEditRights(node);

    // When
    editorService.updateTitle("portal-test", node.getUUID(), "TestDocumentMary.docx", USER_USERNAME);

    // Then
    assertFalse(node.getParent().hasNode("Test Document.docx"));
    assertTrue(node.getParent().hasNode("TestDocumentMary.docx"));
    node.remove();
  }

  /**
   * A user who may not add documents in the document's folder is not allowed to
   * rename it: the document keeps its name and its permissions. The user's
   * identity is registered for the test with a plain membership, since an
   * identity another test left registered may carry other memberships.
   */
  @Test
  public void testUpdateTitleRefusedWhenUserCannotRename() throws Exception {
    // Given
    NodeImpl node = createDocument("Test Document Refused.docx", "nt:file", "testContent", false);
    NodeImpl folder = (NodeImpl) node.getParent();
    IdentityRegistry identityRegistry = getContainer().getComponentInstanceOfType(IdentityRegistry.class);
    Identity registeredIdentity = identityRegistry.getIdentity(USER_USERNAME);
    identityRegistry.register(new Identity(USER_USERNAME, Set.of(new MembershipEntry("/platform/users", "member"))));
    try {
      folder.addMixin("mix:referenceable");
      folder.addMixin("exo:privilegeable");
      folder.setPermissions(Map.of(IdentityConstants.ANY,
                                   new String[] { PermissionType.READ },
                                   "*:/platform/administrators",
                                   PermissionType.ALL));
      folder.save();
      String name = node.getName();
      assertFalse(node.getACL().getPermissions(USER_USERNAME).contains(PermissionType.REMOVE));

      // When
      editorService.updateTitle("portal-test", node.getUUID(), "Renamed Document.docx", USER_USERNAME);

      // Then
      startSessionAs("root");
      node = (NodeImpl) session.getNodeByUUID(node.getUUID());
      assertEquals(name, node.getName());
      assertFalse(node.getACL().getPermissions(USER_USERNAME).contains(PermissionType.REMOVE));
    } finally {
      identityRegistry.unregister(USER_USERNAME);
      if (registeredIdentity != null) {
        identityRegistry.register(registeredIdentity);
      }
      startSessionAs("root");
      session.getNodeByUUID(folder.getUUID()).remove();
      session.save();
    }
  }

  /**
   * A user who may add documents in the folder and edit the document, but not
   * remove it, is not allowed to rename it: the editor does not offer the
   * rename, the document keeps its name and its folder is left unchanged, and
   * the user gains no right on it. A user who may remove the document but not
   * set its properties is not offered the rename either.
   */
  @Test
  public void testUpdateTitleRefusedWhenUserCannotRemoveTheDocument() throws Exception {
    // Given
    NodeImpl node = createDocument("Test Document Not Removable.docx", "nt:file", "testContent", false);
    NodeImpl folder = (NodeImpl) node.getParent();
    String folderPath = folder.getPath();
    IdentityRegistry identityRegistry = getContainer().getComponentInstanceOfType(IdentityRegistry.class);
    Identity registeredIdentity = identityRegistry.getIdentity(USER_USERNAME);
    identityRegistry.register(new Identity(USER_USERNAME, Set.of(new MembershipEntry("/platform/users", "member"))));
    try {
      folder.addMixin("exo:privilegeable");
      folder.setPermissions(Map.of(USER_USERNAME,
                                   new String[] { PermissionType.READ, PermissionType.ADD_NODE, PermissionType.SET_PROPERTY },
                                   "*:/platform/administrators",
                                   PermissionType.ALL));
      folder.save();
      List<String> editRights = List.of(PermissionType.READ, PermissionType.ADD_NODE, PermissionType.SET_PROPERTY);
      setUserPermissions(node, editRights);
      String name = node.getName();
      assertFalse(canUserRename(identityRegistry, node));

      // When
      editorService.updateTitle("portal-test", node.getUUID(), "Renamed Not Removable Document.docx", USER_USERNAME);

      // Then
      startSessionAs("root");
      node = (NodeImpl) session.getNodeByUUID(node.getUUID());
      assertEquals(name, node.getName());
      assertEquals(editRights, node.getACL().getPermissions(USER_USERNAME));
      // A refused rename writes nothing, on the folder either
      assertFalse(node.getParent().isNodeType("mix:referenceable"));

      setUserPermissions(node, List.of(PermissionType.READ, PermissionType.ADD_NODE, PermissionType.REMOVE));
      assertFalse(canUserRename(identityRegistry, node));
    } finally {
      identityRegistry.unregister(USER_USERNAME);
      if (registeredIdentity != null) {
        identityRegistry.register(registeredIdentity);
      }
      startSessionAs("root");
      session.getItem(folderPath).remove();
      session.save();
    }
  }

  private void setUserPermissions(NodeImpl node, List<String> permissions) throws Exception {
    if (node.canAddMixin("exo:privilegeable")) {
      node.addMixin("exo:privilegeable");
    }
    node.setPermissions(Map.of(USER_USERNAME,
                               permissions.toArray(new String[0]),
                               "*:/platform/administrators",
                               PermissionType.ALL));
    node.save();
    assertEquals(permissions, node.getACL().getPermissions(USER_USERNAME));
  }

  /**
   * Evaluates the editor's rename check with the user's own session, which
   * takes its identity from the current conversation state.
   */
  private boolean canUserRename(IdentityRegistry identityRegistry, NodeImpl node) throws Exception {
    ConversationState currentState = ConversationState.getCurrent();
    ConversationState userState = new ConversationState(identityRegistry.getIdentity(USER_USERNAME));
    ConversationState.setCurrent(userState);
    SessionProvider userProvider = new SessionProvider(userState);
    try {
      Node userNode = userProvider.getSession("portal-test", SessionProviderService.getRepository())
                                  .getNodeByUUID(node.getUUID());
      return ((OnlyofficeEditorServiceImpl) editorService).canRenameDocument(userNode);
    } finally {
      userProvider.close();
      ConversationState.setCurrent(currentState);
    }
  }

  /**
   * Test update title when new title is empty
   */
  @Test
  public void testUpdateTitleWhenNewTitleIsEmpty() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", false);

    // When
    editorService.updateTitle("portal-test", node.getUUID(), "", USER_USERNAME);

    // Then
    assertTrue(node.getParent().hasNode("Test Document.docx"));
    node.remove();
  }

  /**
   * Test update title when not found document
   */
  @Test
  public void testUpdateTitleWhenNotFoundDocument() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", false);

    // When
    editorService.updateTitle(null, "docId", "TestDocumentMary.docx", USER_USERNAME);

    // Then
    assertTrue(node.getParent().hasNode("Test Document.docx"));
    node.remove();

  }

  /**
   * Test user joined and leaved
   */
  @Test
  public void testUserJoinedAndLeaved() throws Exception {
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    DocumentStatus status = new DocumentStatus.Builder().status(1L)
                                                        .users(new String[] { USER_USERNAME })
                                                        .userId(USER_USERNAME)
                                                        .key(config.getDocument().getKey())
                                                        .build();

    assertFalse(config.isOpen());
    editorService.updateDocument(status);
    Config currentConfig = editorService.getEditorByKey(USER_USERNAME,config.getDocument().getKey());
    assertTrue(currentConfig.isOpen());
    assertFalse(currentConfig.isClosed());
    status = new DocumentStatus.Builder().status(4L)
                                         .userId(USER_USERNAME)
                                         .users(new String[] {})
                                         .key(config.getDocument().getKey())
                                         .build();
    editorService.updateDocument(status);

    Config result = editorService.getEditorByKey(USER_USERNAME,config.getDocument().getKey());
    assertNotNull(result);
    assertTrue(result.isClosed());
    assertFalse(result.isOpen());
    node.remove();
  }


  /**
   * Test late status 2 after status 4. The config must remain resolvable by key
   * during the grace period so a late final-save callback does not fail with
   * File key not found.
   */
  @Test
  public void testLateFinalSaveAfterClosedWithoutChangesKeepsConfigResolvable() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    String key = config.getDocument().getKey();

    DocumentStatus openStatus = new DocumentStatus.Builder().status(1L)
                                                            .users(new String[] { USER_USERNAME })
                                                            .userId(USER_USERNAME)
                                                            .key(key)
                                                            .build();
    editorService.updateDocument(openStatus);

    DocumentStatus closedStatus = new DocumentStatus.Builder().status(4L)
                                                              .users(new String[] {})
                                                              .userId(USER_USERNAME)
                                                              .key(key)
                                                              .build();
    editorService.updateDocument(closedStatus);

    Config closedConfig = editorService.getEditorByKey(USER_USERNAME, key);
    assertNotNull(closedConfig);
    assertTrue(closedConfig.isClosed());

    DocumentStatus lateFinalStatus = new DocumentStatus.Builder().status(2L)
                                                                 .users(new String[] { USER_USERNAME })
                                                                 .userId(USER_USERNAME)
                                                                 .key(key)
                                                                 .build();
    editorService.updateDocument(lateFinalStatus);

    Config retainedConfig = editorService.getEditorByKey(USER_USERNAME, key);
    assertNotNull(retainedConfig);
    assertTrue(retainedConfig.isClosed());
    node.remove();
  }

  /**
   * Test reopening after a terminal close creates a fresh active key while the
   * old key remains resolvable for late callbacks.
   */
  @Test
  public void testReopenAfterCloseCreatesNewKeyAndRetainsOldKey() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    Config firstConfig = editorService.createEditor("http",
                                                    "127.0.0.1",
                                                    8080,
                                                    USER_USERNAME,
                                                    null,
                                                    node.getUUID(),
                                                    OnlyofficeEditorService.EDIT_MODE);
    String oldKey = firstConfig.getDocument().getKey();

    DocumentStatus openStatus = new DocumentStatus.Builder().status(1L)
                                                            .users(new String[] { USER_USERNAME })
                                                            .userId(USER_USERNAME)
                                                            .key(oldKey)
                                                            .build();
    editorService.updateDocument(openStatus);

    DocumentStatus closedStatus = new DocumentStatus.Builder().status(4L)
                                                              .users(new String[] {})
                                                              .userId(USER_USERNAME)
                                                              .key(oldKey)
                                                              .build();
    editorService.updateDocument(closedStatus);

    Config secondConfig = editorService.createEditor("http",
                                                     "127.0.0.1",
                                                     8080,
                                                     USER_USERNAME,
                                                     null,
                                                     node.getUUID(),
                                                     OnlyofficeEditorService.EDIT_MODE);
    String newKey = secondConfig.getDocument().getKey();

    assertFalse(oldKey.equals(newKey));
    Config oldConfig = editorService.getEditorByKey(USER_USERNAME, oldKey);
    assertNotNull(oldConfig);
    assertTrue(oldConfig.isClosed());
    assertNotNull(editorService.getEditorByKey(USER_USERNAME, newKey));
    node.remove();
  }

  /**
   * Test a closed config does not block another user from opening the same
   * document.
   */
  @Test
  public void testClosedConfigDoesNotBlockAnotherUserOpeningDocument() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    Config firstConfig = editorService.createEditor("http",
                                                    "127.0.0.1",
                                                    8080,
                                                    USER_USERNAME,
                                                    null,
                                                    node.getUUID(),
                                                    OnlyofficeEditorService.EDIT_MODE);
    String oldKey = firstConfig.getDocument().getKey();

    DocumentStatus openStatus = new DocumentStatus.Builder().status(1L)
                                                            .users(new String[] { USER_USERNAME })
                                                            .userId(USER_USERNAME)
                                                            .key(oldKey)
                                                            .build();
    editorService.updateDocument(openStatus);

    DocumentStatus closeStatus = new DocumentStatus.Builder().status(4L)
                                                             .users(new String[] {})
                                                             .userId(USER_USERNAME)
                                                             .key(oldKey)
                                                             .build();
    editorService.updateDocument(closeStatus);

    Config rootConfig = editorService.createEditor("http",
                                                   "127.0.0.1",
                                                   8080,
                                                   "root",
                                                   null,
                                                   node.getUUID(),
                                                   OnlyofficeEditorService.EDIT_MODE);

    assertNotNull(rootConfig);
    assertFalse(oldKey.equals(rootConfig.getDocument().getKey()));
    assertNotNull(editorService.getEditorByKey(USER_USERNAME, oldKey));
    assertNotNull(editorService.getEditorByKey("root", rootConfig.getDocument().getKey()));
    node.remove();
  }

  /**
   * Test a terminal callback without a usable user id can resolve the only
   * config for the key.
   */
  @Test
  public void testTerminalCallbackWithoutUserIdFallsBackToOnlyConfig() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    Config config = editorService.createEditor("http",
                                               "127.0.0.1",
                                               8080,
                                               USER_USERNAME,
                                               null,
                                               node.getUUID(),
                                               OnlyofficeEditorService.EDIT_MODE);
    String key = config.getDocument().getKey();

    DocumentStatus status = new DocumentStatus.Builder().status(4L)
                                                        .users(new String[] {})
                                                        .key(key)
                                                        .build();
    editorService.updateDocument(status);

    Config closedConfig = editorService.getEditorByKey(USER_USERNAME, key);
    assertNotNull(closedConfig);
    assertTrue(closedConfig.isClosed());
    node.remove();
  }

  /**
   * Test duplicate terminal final-save callbacks are idempotent and keep the
   * key resolvable.
   */
  @Test
  public void testDuplicateFinalSaveCallbackIsIdempotent() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    Config config = editorService.createEditor("http",
                                               "127.0.0.1",
                                               8080,
                                               USER_USERNAME,
                                               null,
                                               node.getUUID(),
                                               OnlyofficeEditorService.EDIT_MODE);
    String key = config.getDocument().getKey();

    DocumentStatus status = new DocumentStatus.Builder().status(2L)
                                                        .users(new String[] { USER_USERNAME })
                                                        .userId(USER_USERNAME)
                                                        .key(key)
                                                        .build();
    editorService.updateDocument(status);
    editorService.updateDocument(status);

    Config retainedConfig = editorService.getEditorByKey(USER_USERNAME, key);
    assertNotNull(retainedConfig);
    assertTrue(retainedConfig.isClosed());
    node.remove();
  }

  /**
   * Test status 3 with a content URL retains the config and persists the
   * recovery error.
   */
  @Test
  public void testSavingErrorWithContentUrlRetainsConfigAndPersistsError() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    Config config = editorService.createEditor("http",
                                               "127.0.0.1",
                                               8080,
                                               USER_USERNAME,
                                               null,
                                               node.getUUID(),
                                               OnlyofficeEditorService.EDIT_MODE);
    String key = config.getDocument().getKey();

    DocumentStatus status = new DocumentStatus.Builder().status(3L)
                                                        .users(new String[] { USER_USERNAME })
                                                        .userId(USER_USERNAME)
                                                        .url("http://127.0.0.1:8080/editor/")
                                                        .key(key)
                                                        .build();
    editorService.updateDocument(status);

    Config retainedConfig = editorService.getEditorByKey(USER_USERNAME, key);
    assertNotNull(retainedConfig);
    assertNotNull(retainedConfig.getError());
    assertEquals("Error in editor (0). Last change was successfully saved", retainedConfig.getError());
    node.remove();
  }

  /**
   * Test local state after soft close reports saved with no active users.
   */
  @Test
  public void testGetStateAfterSoftCloseReportsSaved() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    Config config = editorService.createEditor("http",
                                               "127.0.0.1",
                                               8080,
                                               USER_USERNAME,
                                               null,
                                               node.getUUID(),
                                               OnlyofficeEditorService.EDIT_MODE);
    String key = config.getDocument().getKey();

    DocumentStatus closeStatus = new DocumentStatus.Builder().status(4L)
                                                             .users(new String[] {})
                                                             .userId(USER_USERNAME)
                                                             .key(key)
                                                             .build();
    editorService.updateDocument(closeStatus);

    ChangeState state = editorService.getState(USER_USERNAME, key);
    assertTrue(state.isSaved());
    assertEquals(0, state.getUsers().length);
    node.remove();
  }

  /**
   * The editor service validates a Document Server token for the purpose of
   * the endpoint that received it.
   */
  @Test
  public void testValidateToken() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    String key = config.getDocument().getKey();

    String callback = signedToken(Map.of("key", key), "callback", SECRET_KEY);
    String download = signedToken(Map.of("key", key), "download", SECRET_KEY);
    String downloadByUrl = signedToken(Map.of("url", config.getDocument().getUrl()), "download", SECRET_KEY);

    assertTrue(editorService.validateToken(callback, key, DocumentServerOperation.CALLBACK));
    assertFalse(editorService.validateToken(callback, key, DocumentServerOperation.DOWNLOAD));
    assertTrue(editorService.validateToken(download, key, DocumentServerOperation.DOWNLOAD));
    assertFalse(editorService.validateToken(download, key, DocumentServerOperation.CALLBACK));
    // a download token naming the file by URL is bound to the user and key of the content URL
    assertFalse(editorService.validateToken(downloadByUrl, key, DocumentServerOperation.DOWNLOAD));
    assertTrue(editorService.validateDownloadToken(downloadByUrl, USER_USERNAME, key));
    assertFalse(editorService.validateDownloadToken(downloadByUrl, "another-user", key));
    assertFalse(editorService.validateDownloadToken(downloadByUrl, USER_USERNAME, "another-key"));
    assertTrue(editorService.validateDownloadToken(download, "another-user", key));
    assertFalse(editorService.validateDownloadToken(callback, USER_USERNAME, key));
    assertFalse(editorService.validateToken(signedToken(Map.of("key", key), "callback", "WRONG-SECRET-KEY-hwExSQoSe97tw8gyYNhqnM1biHb"),
                                            key,
                                            DocumentServerOperation.CALLBACK));
    assertFalse(editorService.validateToken(signedToken(Map.of("key", "wrong-document-key"), "callback", SECRET_KEY),
                                            key,
                                            DocumentServerOperation.CALLBACK));
    // the deprecated method validates as a download
    assertTrue(editorService.validateToken(download, key));
    assertFalse(editorService.validateToken(callback, key));
    node.remove();
  }

  /**
   * Force-save is posted to the Document Server's command service under
   * {@code /coauthoring/}, which a reverse proxy that routes the Document
   * Server by path may forward without forwarding {@code /command}, which
   * ONLYOFFICE Docs 10.0 also serves: such a proxy hands {@code /command} to
   * eXo, which answers 404.
   */
  @Test
  public void testTheCommandServiceUrlIsTheOneProxiesRoute() {
    String commandServiceUrl = ((OnlyofficeEditorServiceImpl) editorService).commandServiceUrl;
    assertTrue(commandServiceUrl, commandServiceUrl.endsWith("/coauthoring/CommandService.ashx"));
  }

  /**
   * The content URLs the service builds are accepted for their user and key
   * and for no other: an editor's, the copy another user gets of it, and an
   * anonymous visitor's viewer, whose user is {@code null}.
   */
  @Test
  public void testTheContentUrlsTheServiceBuildsOpenTheirUserAndKeyOnly() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", true);
    Node viewed = createDocument("Anonymous Viewed Document.docx", "nt:file", "viewedContent", false);
    Config own = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    Config copy = editorService.createEditor("http", "127.0.0.1", 8080, "root", null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    startAnonymousSession();
    Config viewer = editorService.createViewer("http", "127.0.0.1", 8080, null, null, viewed.getUUID());

    try {
      String key = own.getDocument().getKey();
      assertEquals(key, copy.getDocument().getKey());
      assertTrue(own.getDocument().getUrl().endsWith("/onlyoffice/editor/content/" + USER_USERNAME + "/" + key));
      assertTrue(copy.getDocument().getUrl().endsWith("/onlyoffice/editor/content/root/" + key));
      assertTrue(viewer.getDocument().getUrl().endsWith("/onlyoffice/editor/content/null/" + viewer.getDocument().getKey()));
      assertDownloadedBy(own, USER_USERNAME, "root");
      assertDownloadedBy(copy, "root", USER_USERNAME);
      assertDownloadedBy(editorService.getEditor("root", copy.getWorkspace(), copy.getPath()), "root", USER_USERNAME);
      assertDownloadedBy(viewer, "null", USER_USERNAME);
    } finally {
      node.remove();
      viewed.remove();
    }
  }

  private Map<String, Config> viewerCacheOf(String id) {
    return onlyofficeEditorService.viewerCache.get(id);
  }

  private void assertDownloadedBy(Config config, String user, String anotherUser) {
    String key = config.getDocument().getKey();
    String token = DocumentServerFixture.load(DocumentServerFixture.DOWNLOAD_DOCUMENT)
                                        .downloadToken(config.getDocument().getUrl(), SECRET_KEY);

    assertTrue(config.getDocument().getUrl(), editorService.validateDownloadToken(token, user, key));
    assertFalse(config.getDocument().getUrl(), editorService.validateDownloadToken(token, anotherUser, key));
    assertFalse(config.getDocument().getUrl(), editorService.validateDownloadToken(token, user, key + "0"));
  }

  private static String signedToken(Map<String, Object> payload, String operation, String secret) {
    return Jwts.builder()
               .setSubject("exo-onlyoffice")
               .claim("payload", payload)
               .claim("operation", operation)
               .expiration(new Date(System.currentTimeMillis() + 300_000))
               .signWith(Keys.hmacShaKeyFor(secret.getBytes()))
               .compact();
  }

  /**
   * Test get list of versions
   */
  @Test
  public void testGetVersions() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", false);
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    DocumentStatus status = new DocumentStatus.Builder().status(6L)
                                                        .users(new String[] { USER_USERNAME })
                                                        .userId(USER_USERNAME)
                                                        .saved(true)
                                                        .key(config.getDocument().getKey())
                                                        .comment("Document updated")
                                                        .build();
    editorService.updateDocument(status);

    // When
    List<Version> versions = editorService.getVersions("portal-test", node.getUUID(), 3, 0);

    // Then
    assertNotNull(versions);
    assertEquals(1, versions.size());
    Version version1 = versions.get(0);
    assertEquals(USER_USERNAME, version1.getAuthor());
    assertEquals(1, version1.getVersionPageNumber());
    assertEquals(USER_FULL_NAME, version1.getFullName());
    assertNotNull(version1.getVersionLabels());
    assertEquals(1, version1.getVersionLabels().length);
    assertEquals("Document updated", version1.getVersionLabels()[0]);
    node.remove();
  }

  @Test
  public void testVersionAccumulationSameUser() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", false);
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    String key = config.getDocument().getKey();

    DocumentStatus openStatus = new DocumentStatus.Builder().status(1L)
                                                            .users(new String[] { USER_USERNAME })
                                                            .userId(USER_USERNAME)
                                                            .key(key)
                                                            .saved(true)
                                                            .build();
    editorService.updateDocument(openStatus);

    editorService.downloadVersion(USER_USERNAME, key, false, false, null, null);
    editorService.downloadVersion(USER_USERNAME, key, false, false, null, null);

    List<Version> versions = editorService.getVersions("portal-test", node.getUUID(), 10, 0);
    assertNotNull(versions);
    assertEquals("Same user saves create versions (each downloadVersion call creates 1 version)", 2, versions.size());
    Version v1 = versions.get(0);
    Version v2 = versions.get(1);
    assertEquals(USER_USERNAME, v1.getAuthor());
    assertEquals(USER_USERNAME, v2.getAuthor());
    node.remove();
  }

  @Test
  public void testVersionAccumulationDifferentUsers() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", false);
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    String key = config.getDocument().getKey();

    DocumentStatus openStatus = new DocumentStatus.Builder().status(1L)
                                                            .users(new String[] { USER_USERNAME })
                                                            .userId(USER_USERNAME)
                                                            .key(key)
                                                            .saved(true)
                                                            .build();
    editorService.updateDocument(openStatus);

    editorService.downloadVersion(USER_USERNAME, key, false, false, null, null);

    editorService.createEditor("http", "127.0.0.1", 8080, "root", null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    DocumentStatus openStatus2 = new DocumentStatus.Builder().status(1L)
                                                             .users(new String[] { "root" })
                                                             .userId("root")
                                                             .key(key)
                                                             .saved(true)
                                                             .build();
    editorService.updateDocument(openStatus2);
    editorService.downloadVersion("root", key, false, false, null, null);

    List<Version> versions = editorService.getVersions("portal-test", node.getUUID(), 10, 0);
    assertNotNull(versions);
    assertEquals("Different user saves produce separate versions", 2, versions.size());
    assertEquals(USER_USERNAME, versions.get(0).getAuthor());
    assertEquals("root", versions.get(1).getAuthor());
    node.remove();
  }

  @Test
  public void testVersionAccumulationAfterForcesave() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", false);
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    String key = config.getDocument().getKey();

    DocumentStatus openStatus = new DocumentStatus.Builder().status(1L)
                                                            .users(new String[] { USER_USERNAME })
                                                            .userId(USER_USERNAME)
                                                            .key(key)
                                                            .saved(true)
                                                            .build();
    editorService.updateDocument(openStatus);

    editorService.downloadVersion(USER_USERNAME, key, false, false, null, null);
    editorService.downloadVersion(USER_USERNAME, key, false, true, null, null);
    editorService.downloadVersion(USER_USERNAME, key, false, false, null, null);

    List<Version> versions = editorService.getVersions("portal-test", node.getUUID(), 10, 0);
    assertNotNull(versions);
    assertEquals("Three saves (normal, forcesave, normal) produce 3 versions", 3, versions.size());
    assertEquals(USER_USERNAME, versions.get(0).getAuthor());
    assertEquals(USER_USERNAME, versions.get(1).getAuthor());
    assertEquals(USER_USERNAME, versions.get(2).getAuthor());
    node.remove();
  }

  @Test
  public void testVersionOwnerReadFromLiveNode() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Test Document.docx", "nt:file", "testContent", false);
    String nodePath = node.getPath();
    Config config = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    String key = config.getDocument().getKey();

    DocumentStatus openStatus = new DocumentStatus.Builder().status(1L)
                                                            .users(new String[] { USER_USERNAME })
                                                            .userId(USER_USERNAME)
                                                            .key(key)
                                                            .saved(true)
                                                            .build();
    editorService.updateDocument(openStatus);

    assertTrue("Node should be versionable", node.isNodeType("mix:versionable"));

    editorService.downloadVersion(USER_USERNAME, key, false, false, null, null);

    Node reloaded = editorService.getDocument(null, nodePath);
    assertTrue("eoo:versionOwner should be present on live node after save",
               reloaded.hasProperty("eoo:versionOwner"));

    editorService.downloadVersion(USER_USERNAME, key, false, true, null, null);

    reloaded = editorService.getDocument(null, nodePath);
    assertTrue("eoo:versionOwner should be present on live node after forcesave",
               reloaded.hasProperty("eoo:versionOwner"));

    editorService.downloadVersion(USER_USERNAME, key, false, false, null, null);

    reloaded = editorService.getDocument(null, nodePath);
    assertTrue("eoo:versionOwner should be present on live node after second normal save",
               reloaded.hasProperty("eoo:versionOwner"));

    javax.jcr.version.VersionHistory vh = reloaded.getVersionHistory();
    assertTrue("Should have at least 2 versions (root + saved)", vh.getAllVersions().getSize() >= 2);
    node.remove();
  }

  /**
   * Regression test for the MCP MODIFY versioning bug: saveNewVersion() on a
   * versionable document that is left checked-in (the normal persisted state once
   * a version exists) must make the NEW bytes the CURRENT/displayed content, not
   * only add them to the version history while the live node stays on the prior
   * version. Mirrors the editor save-back path which checks the node out before
   * updating jcr:data and creating the version.
   */
  @Test
  public void testSaveNewVersionAdvancesCurrentContentOnCheckedInNode() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Modify Version Test.docx", "nt:file", "v1-original-content", true);
    String nodePath = node.getPath();

    // Establish a prior version (v1) and leave the node checked-in, exactly the
    // state in which the old saveNewVersion() failed to advance the current content.
    node.checkin();
    assertFalse("Precondition: the node must be checked-in before the modify", node.isCheckedOut());

    byte[] newBytes = "v2-timeline-new-content".getBytes(java.nio.charset.StandardCharsets.UTF_8);
    onlyofficeEditorService.saveNewVersion(node, newBytes, USER_USERNAME);

    // Reload from the workspace to read the CURRENT (displayed) content.
    Node reloaded = editorService.getDocument(null, nodePath);
    String currentContent = reloaded.getNode("jcr:content").getProperty("jcr:data").getString();
    assertEquals("saveNewVersion must make the new bytes the current/displayed content",
                 "v2-timeline-new-content",
                 currentContent);

    // The prior content must be preserved as an older version, and the new content
    // is now the base (current) version.
    javax.jcr.version.VersionHistory vh = reloaded.getVersionHistory();
    assertTrue("A prior version must be preserved in history (root + v1 [+ new])",
               vh.getAllVersions().getSize() >= 2);

    node.remove();
  }

  /**
   * saveNewVersion() on a checked-out versionable node (e.g. right after a previous
   * edit) must still make the new bytes current and create a new version.
   */
  @Test
  public void testSaveNewVersionAdvancesCurrentContentOnCheckedOutNode() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Modify Version Test2.docx", "nt:file", "original", true);
    String nodePath = node.getPath();
    assertTrue("Precondition: freshly versionable node is checked-out", node.isCheckedOut());

    byte[] newBytes = "brand-new-bytes".getBytes(java.nio.charset.StandardCharsets.UTF_8);
    onlyofficeEditorService.saveNewVersion(node, newBytes, USER_USERNAME);

    Node reloaded = editorService.getDocument(null, nodePath);
    assertEquals("New bytes must be the current content",
                 "brand-new-bytes",
                 reloaded.getNode("jcr:content").getProperty("jcr:data").getString());

    node.remove();
  }

  /**
   * A thumbnail conversion run as a user who is editing the document does not
   * change the key a joining co-editor gets: the conversion config is not an
   * active config, so it does not hide the editing user's own config.
   */
  @Test
  public void testConversionByEditingUserKeepsJoinerInEditingSession() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Conversion Join Test.docx", "nt:file", "testContent", true);
    String editingKey = openEditor(node, USER_USERNAME).getDocument().getKey();
    openInDocumentServer(USER_USERNAME, editingKey);

    createConversionConfig(node, USER_USERNAME);
    Config joinerConfig = openEditor(node, "root");

    assertEquals(editingKey, joinerConfig.getDocument().getKey());
    node.remove();
  }

  /**
   * A conversion config is closed and is not an active config of the document,
   * and the Document Server still fetches the document content by its key.
   */
  @Test
  public void testConversionConfigIsClosedAndServesContentByKey() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Conversion Content Test.docx", "nt:file", "testContent", true);

    String conversionKey = createConversionConfig(node, USER_USERNAME);

    assertTrue(rdbmsStorage().getConfigsByKey(conversionKey).get(USER_USERNAME).isClosed());
    assertFalse(onlyofficeEditorService.cachedEditorConfigStorage.getActiveConfigsByDocId(node.getUUID())
                                                                   .containsKey(USER_USERNAME));
    DocumentContent documentContent = editorService.getContent(USER_USERNAME, conversionKey);
    assertEquals("testContent", IOUtils.toString(documentContent.getData(), "UTF-8"));
    node.remove();
  }

  /**
   * A joining co-editor copies the config of a user who is in the Document
   * Server session, not an active config nobody opened. The configs map
   * iterates "mary" before "john", so copying its first config would join the
   * unopened key.
   */
  @Test
  public void testJoinerCopiesOpenConfigRatherThanUnopenedOne() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Open Config Join Test.docx", "nt:file", "testContent", true);
    String editingKey = openEditor(node, USER_USERNAME).getDocument().getKey();
    openInDocumentServer(USER_USERNAME, editingKey);
    String unopenedKey = storeUnopenedConversionConfig(node, "mary");

    Map<String, Config> activeConfigs = onlyofficeEditorService.cachedEditorConfigStorage.getActiveConfigsByDocId(node.getUUID());
    assertEquals(Set.of(USER_USERNAME, "mary"), activeConfigs.keySet());
    assertEquals("mary", activeConfigs.keySet().iterator().next());
    Config joinerConfig = openEditor(node, "root");

    org.junit.Assert.assertNotEquals(editingKey, unopenedKey);
    assertEquals(editingKey, joinerConfig.getDocument().getKey());
    node.remove();
  }

  /**
   * The one-time cleanup closes the active conversion configs no editor opened,
   * leaves every other config as it was, and clears the cached configs.
   */
  @Test
  public void testCloseUnopenedConversionConfigs() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Cleanup Test.docx", "nt:file", "testContent", true);
    String docId = node.getUUID();
    String editingKey = openEditor(node, USER_USERNAME).getDocument().getKey();
    openInDocumentServer(USER_USERNAME, editingKey);
    openEditor(node, "root");
    String unopenedKey = storeUnopenedConversionConfig(node, "mary");
    String closedConversionKey = createConversionConfig(node, USER_USERNAME);
    Config closedConversionConfig = rdbmsStorage().getConfigsByKey(closedConversionKey).get(USER_USERNAME);
    long closedConversionTime = System.currentTimeMillis() - 60000;
    closedConversionConfig.setClosedTime(closedConversionTime);
    onlyofficeEditorService.cachedEditorConfigStorage.saveConfig(List.of(closedConversionKey, docId), closedConversionConfig, false);

    Node openedNode = createDocument("Cleanup Opened Test.docx", "nt:file", "testContent", true);
    String openedConversionKey = storeUnopenedConversionConfig(openedNode, "mary");
    openInDocumentServer("mary", openedConversionKey);

    assertTrue(onlyofficeEditorService.cachedEditorConfigStorage.getActiveConfigsByDocId(docId).containsKey("mary"));

    editorService.closeUnopenedConversionConfigs();

    assertEquals(Set.of(USER_USERNAME, "root"),
                 onlyofficeEditorService.cachedEditorConfigStorage.getActiveConfigsByDocId(docId).keySet());
    assertTrue(rdbmsStorage().getConfigsByKey(unopenedKey).get("mary").isClosed());
    assertTrue(rdbmsStorage().getConfigsByKey(editingKey).get(USER_USERNAME).isOpen());
    assertTrue(rdbmsStorage().getConfigsByKey(editingKey).get("root").isCreated());
    assertEquals(Long.valueOf(closedConversionTime),
                 rdbmsStorage().getConfigsByKey(closedConversionKey).get(USER_USERNAME).getClosedTime());
    Config openedConversionConfig = rdbmsStorage().getConfigsByKey(openedConversionKey).get("mary");
    assertTrue(openedConversionConfig.isOpen());
    assertNull(openedConversionConfig.getClosedTime());
    node.remove();
    openedNode.remove();
  }

  /**
   * An editor opening purges at most one batch of expired closed configs,
   * oldest first, evicts from the cache the configs it deleted, and the next
   * opening purges what is left.
   */
  @Test
  public void testExpiredClosedConfigsArePurgedOneBatchPerEditorOpening() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Purge Batch Test.docx", "nt:file", "testContent", true);
    long expiredTime = System.currentTimeMillis() - onlyofficeEditorService.closedConfigRetentionMs() - 60000;
    List<String> keys = new ArrayList<>();
    for (int i = 0; i <= OnlyofficeEditorServiceImpl.CLOSED_CONFIGS_PURGE_BATCH; i++) {
      String key = createConversionConfig(node, USER_USERNAME);
      Config config = rdbmsStorage().getConfigsByKey(key).get(USER_USERNAME);
      config.setClosedTime(expiredTime);
      onlyofficeEditorService.cachedEditorConfigStorage.saveConfig(List.of(key, node.getUUID()), config, false);
      keys.add(key);
    }
    String newestKey = keys.get(OnlyofficeEditorServiceImpl.CLOSED_CONFIGS_PURGE_BATCH);
    String oldestKey = keys.get(0);
    assertFalse(onlyofficeEditorService.cachedEditorConfigStorage.getConfigsByKey(oldestKey).isEmpty());

    onlyofficeEditorService.cleanupExpiredClosedConfigs();

    for (String key : keys.subList(0, OnlyofficeEditorServiceImpl.CLOSED_CONFIGS_PURGE_BATCH)) {
      assertTrue(rdbmsStorage().getConfigsByKey(key).isEmpty());
    }
    assertTrue(onlyofficeEditorService.cachedEditorConfigStorage.getConfigsByKey(oldestKey).isEmpty());
    assertFalse(rdbmsStorage().getConfigsByKey(newestKey).isEmpty());

    onlyofficeEditorService.cleanupExpiredClosedConfigs();

    assertTrue(rdbmsStorage().getConfigsByKey(newestKey).isEmpty());
    node.remove();
  }

  /**
   * A content write outside the editor (an upload of a new version) closes every
   * active session of the document without deleting it: the next opening gets a
   * new key, a late open callback of the stale key does not reactivate it, its
   * callbacks still resolve, and the open editors are told.
   */
  @Test
  public void testContentUpdatedOutsideEditorClosesSessionsAndNextOpenGetsNewKey() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Outside Write Test.docx", "nt:file", "testContent", true);
    String docId = node.getUUID();
    String staleKey = openEditor(node, USER_USERNAME).getDocument().getKey();
    openInDocumentServer(USER_USERNAME, staleKey);
    assertEquals(staleKey, openEditor(node, "root").getDocument().getKey());
    AtomicReference<DocumentStatus> notified = new AtomicReference<>();
    OnlyofficeEditorListener listener = outsideWriteListener(docId, notified);
    editorService.addListener(listener);
    try {
      editorService.contentUpdatedOutsideEditor(docId, "mary");
    } finally {
      editorService.removeListener(listener);
    }

    assertTrue(onlyofficeEditorService.cachedEditorConfigStorage.getActiveConfigsByDocId(docId).isEmpty());
    Map<String, Config> staleConfigs = rdbmsStorage().getConfigsByKey(staleKey);
    assertEquals(Set.of(USER_USERNAME, "root"), staleConfigs.keySet());
    staleConfigs.values().forEach(c -> {
      assertTrue(c.isClosed());
      assertEquals(OnlyofficeEditorServiceImpl.CONTENT_UPDATED_OUTSIDE_EDITOR, c.getError());
    });
    assertNotNull(notified.get());
    assertEquals("mary", notified.get().getUserId());

    openInDocumentServer(USER_USERNAME, staleKey);
    assertTrue(editorService.getEditorByKey(USER_USERNAME, staleKey).isClosed());
    editorService.updateDocument(new DocumentStatus.Builder().status(3L)
                                                             .users(new String[] { USER_USERNAME, "root" })
                                                             .userId(USER_USERNAME)
                                                             .key(staleKey)
                                                             .build());
    assertTrue(onlyofficeEditorService.cachedEditorConfigStorage.getActiveConfigsByDocId(docId).isEmpty());
    assertEquals(OnlyofficeEditorServiceImpl.CONTENT_UPDATED_OUTSIDE_EDITOR,
                 rdbmsStorage().getConfigsByKey(staleKey).get(USER_USERNAME).getError());
    openInDocumentServer(USER_USERNAME, staleKey);
    assertTrue(onlyofficeEditorService.cachedEditorConfigStorage.getActiveConfigsByDocId(docId).isEmpty());

    String newKey = openEditor(node, USER_USERNAME).getDocument().getKey();
    org.junit.Assert.assertNotEquals(staleKey, newKey);
    editorService.updateDocument(new DocumentStatus.Builder().status(4L)
                                                             .users(new String[] {})
                                                             .userId(USER_USERNAME)
                                                             .key(staleKey)
                                                             .build());
    assertNotNull(editorService.getEditorByKey(USER_USERNAME, staleKey));
    node.remove();
  }

  /**
   * The editor's own save does not close the sessions of its own key, only the
   * other active keys of the document, whose content it makes stale; once the
   * save is over, a write closes every key again.
   */
  @Test
  public void testEditorOwnSaveClosesOnlyTheOtherKeys() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createResourceDocument("Own Save Test.docx");
    String docId = node.getUUID();
    String editingKey = openEditor(node, USER_USERNAME).getDocument().getKey();
    openInDocumentServer(USER_USERNAME, editingKey);
    String otherKey = storeUnopenedConversionConfig(node, "mary");
    // the save stores its own config again once it is over: the state of its key
    // is read right after the content write
    AtomicReference<Boolean> editingKeyOpenDuringSave = new AtomicReference<>();
    OnlyofficeEditorListener listener = new OnlyofficeEditorListener() {
      @Override
      public void onSaved(DocumentStatus status) {
        if (docId.equals(status.getConfig().getDocId())) {
          editingKeyOpenDuringSave.set(rdbmsStorage().getConfigsByKey(editingKey).get(USER_USERNAME).isOpen());
        }
      }

      @Override
      public void onCreate(DocumentStatus status) {
        // Nothing
      }

      @Override
      public void onGet(DocumentStatus status) {
        // Nothing
      }

      @Override
      public void onJoined(DocumentStatus status) {
        // Nothing
      }

      @Override
      public void onLeaved(DocumentStatus status) {
        // Nothing
      }

      @Override
      public void onError(DocumentStatus status) {
        // Nothing
      }
    };
    AtomicReference<DocumentStatus> notified = new AtomicReference<>();
    OnlyofficeEditorListener notifiedListener = outsideWriteListener(docId, notified);
    editorService.addListener(listener);
    editorService.addListener(notifiedListener);
    try {
      editorService.downloadVersion(USER_USERNAME, editingKey, false, false, null, null);
    } finally {
      editorService.removeListener(listener);
      editorService.removeListener(notifiedListener);
    }
    // the editors of the writing key hold the written content: the notification names it
    assertEquals(editingKey, notified.get().getKey());

    assertEquals(Boolean.TRUE, editingKeyOpenDuringSave.get());
    assertTrue(rdbmsStorage().getConfigsByKey(editingKey).get(USER_USERNAME).isOpen());
    Config otherConfig = rdbmsStorage().getConfigsByKey(otherKey).get("mary");
    assertTrue(otherConfig.isClosed());
    assertEquals(OnlyofficeEditorServiceImpl.CONTENT_UPDATED_OUTSIDE_EDITOR, otherConfig.getError());

    editorService.contentUpdatedOutsideEditor(docId, "mary");
    assertTrue(rdbmsStorage().getConfigsByKey(editingKey).get(USER_USERNAME).isClosed());
    node.remove();
  }

  /**
   * An editor session's write closes a hidden older config of the writing user
   * under another key: it would become the user's active config, joined by the
   * next opener, once the writing key closes.
   */
  @Test
  @SuppressWarnings("unchecked")
  public void testEditorWriteClosesAHiddenOlderConfigOfTheWritingUser() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Hidden Writer Config Test.docx", "nt:file", "testContent", true);
    String docId = node.getUUID();
    String olderKey = storeUnopenedConversionConfig(node, USER_USERNAME);
    String writingKey = storeUnopenedConversionConfig(node, USER_USERNAME);
    assertEquals(writingKey,
                 onlyofficeEditorService.cachedEditorConfigStorage.getActiveConfigsByDocId(docId)
                                                                  .get(USER_USERNAME)
                                                                  .getDocument()
                                                                  .getKey());
    java.lang.reflect.Field writeKeyField = OnlyofficeEditorServiceImpl.class.getDeclaredField("EDITOR_WRITE_KEY");
    writeKeyField.setAccessible(true);
    ThreadLocal<String> writeKey = (ThreadLocal<String>) writeKeyField.get(null);
    writeKey.set(writingKey);
    try {
      editorService.contentUpdatedOutsideEditor(docId, USER_USERNAME);
    } finally {
      writeKey.remove();
    }

    assertTrue(rdbmsStorage().getConfigsByKey(olderKey).get(USER_USERNAME).isClosed());
    assertFalse(rdbmsStorage().getConfigsByKey(writingKey).get(USER_USERNAME).isClosed());
    node.remove();
  }

  /**
   * A session reopened after a first close keeps that close's time: closed by a
   * content write, it stays resolvable for the whole retention, not purged by
   * the next opening.
   */
  @Test
  public void testReopenedSessionClosedByAContentWriteIsNotPurgedAtTheNextOpening() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Reopened Session Test.docx", "nt:file", "testContent", true);
    String docId = node.getUUID();
    String staleKey = openEditor(node, USER_USERNAME).getDocument().getKey();
    openInDocumentServer(USER_USERNAME, staleKey);
    Config reopened = rdbmsStorage().getConfigsByKey(staleKey).get(USER_USERNAME);
    reopened.setClosedTime(System.currentTimeMillis() - 3 * 60 * 60 * 1000L);
    onlyofficeEditorService.cachedEditorConfigStorage.saveConfig(List.of(staleKey, docId), reopened, false);
    assertTrue(rdbmsStorage().getConfigsByKey(staleKey).get(USER_USERNAME).isOpen());

    editorService.contentUpdatedOutsideEditor(docId, "mary");
    openEditor(node, "root");

    assertNotNull(rdbmsStorage().getConfigsByKey(staleKey).get(USER_USERNAME));
    node.remove();
  }

  /**
   * A new version written to the document outside the editor, as Documents
   * uploads one, closes its editor sessions once the write is saved.
   */
  @Test
  public void testSavedContentWriteClosesTheEditorSessions() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createResourceDocument("Saved Write Test.docx");
    String staleKey = openEditor(node, USER_USERNAME).getDocument().getKey();
    openInDocumentServer(USER_USERNAME, staleKey);

    Node content = node.getNode("jcr:content");
    content.setProperty("jcr:data", new java.io.ByteArrayInputStream("uploadedContent".getBytes()));
    assertTrue(rdbmsStorage().getConfigsByKey(staleKey).get(USER_USERNAME).isOpen());
    node.save();

    Config staleConfig = rdbmsStorage().getConfigsByKey(staleKey).get(USER_USERNAME);
    assertTrue(staleConfig.isClosed());
    assertEquals(OnlyofficeEditorServiceImpl.CONTENT_UPDATED_OUTSIDE_EDITOR, staleConfig.getError());
    org.junit.Assert.assertNotEquals(staleKey, openEditor(node, USER_USERNAME).getDocument().getKey());
    node.remove();
  }

  /**
   * A save error reported with a content URL for a key that a content write
   * closed keeps the key superseded: a later open notification does not reopen
   * it.
   */
  @Test
  public void testSaveErrorWithUrlKeepsASupersededKeyClosed() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Superseded Error Test.docx", "nt:file", "testContent", true);
    String docId = node.getUUID();
    String staleKey = openEditor(node, USER_USERNAME).getDocument().getKey();
    openInDocumentServer(USER_USERNAME, staleKey);
    editorService.contentUpdatedOutsideEditor(docId, "mary");

    editorService.updateDocument(new DocumentStatus.Builder().status(3L)
                                                             .users(new String[] { USER_USERNAME })
                                                             .userId(USER_USERNAME)
                                                             .url("http://127.0.0.1:8080/editor/")
                                                             .key(staleKey)
                                                             .build());

    assertEquals(OnlyofficeEditorServiceImpl.CONTENT_UPDATED_OUTSIDE_EDITOR,
                 rdbmsStorage().getConfigsByKey(staleKey).get(USER_USERNAME).getError());
    openInDocumentServer(USER_USERNAME, staleKey);
    assertTrue(onlyofficeEditorService.cachedEditorConfigStorage.getActiveConfigsByDocId(docId).isEmpty());
    node.remove();
  }

  /**
   * A not-found status for a key that a content write closed keeps the key
   * superseded: a later open notification does not reopen it.
   */
  @Test
  public void testNotFoundStatusKeepsASupersededKeyClosed() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Superseded Not Found Test.docx", "nt:file", "testContent", true);
    String docId = node.getUUID();
    String staleKey = openEditor(node, USER_USERNAME).getDocument().getKey();
    openInDocumentServer(USER_USERNAME, staleKey);
    editorService.contentUpdatedOutsideEditor(docId, "mary");

    try {
      editorService.updateDocument(new DocumentStatus.Builder().status(0L)
                                                               .users(new String[] { USER_USERNAME })
                                                               .userId(USER_USERNAME)
                                                               .key(staleKey)
                                                               .build());
      org.junit.Assert.fail("A not-found status is reported as an error");
    } catch (OnlyofficeEditorException e) {
      // expected
    }

    assertEquals(OnlyofficeEditorServiceImpl.CONTENT_UPDATED_OUTSIDE_EDITOR,
                 rdbmsStorage().getConfigsByKey(staleKey).get(USER_USERNAME).getError());
    openInDocumentServer(USER_USERNAME, staleKey);
    assertTrue(onlyofficeEditorService.cachedEditorConfigStorage.getActiveConfigsByDocId(docId).isEmpty());
    node.remove();
  }

  /**
   * An open notification whose configs were read before a content write closed
   * the key does not reopen it: the next opening gets a new key.
   */
  @Test
  public void testOpenNotificationReadBeforeAContentWriteDoesNotReopenTheKey() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Callback Race Test.docx", "nt:file", "testContent", true);
    String docId = node.getUUID();
    String staleKey = openEditor(node, USER_USERNAME).getDocument().getKey();
    // the callback reads its key's configs, then the write closes them
    Map<String, Config> readBeforeWrite = rdbmsStorage().getConfigsByKey(staleKey);
    assertTrue(readBeforeWrite.get(USER_USERNAME).isCreated());
    editorService.contentUpdatedOutsideEditor(docId, "mary");

    assertFalse(onlyofficeEditorService.syncUsers(readBeforeWrite, new String[] { USER_USERNAME }));

    Config stored = rdbmsStorage().getConfigsByKey(staleKey).get(USER_USERNAME);
    assertTrue(stored.isClosed());
    assertEquals(OnlyofficeEditorServiceImpl.CONTENT_UPDATED_OUTSIDE_EDITOR, stored.getError());
    assertTrue(onlyofficeEditorService.cachedEditorConfigStorage.getActiveConfigsByDocId(docId).isEmpty());
    org.junit.Assert.assertNotEquals(staleKey, openEditor(node, USER_USERNAME).getDocument().getKey());
    node.remove();
  }

  /**
   * A close notification whose configs were read before a content write closed
   * the key keeps the write's marker: a later open notification does not
   * reopen the key.
   */
  @Test
  public void testCloseNotificationReadBeforeAContentWriteKeepsTheKeyClosed() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Close Race Test.docx", "nt:file", "testContent", true);
    String docId = node.getUUID();
    String staleKey = openEditor(node, USER_USERNAME).getDocument().getKey();
    openInDocumentServer(USER_USERNAME, staleKey);
    Map<String, Config> readBeforeWrite = rdbmsStorage().getConfigsByKey(staleKey);
    assertTrue(readBeforeWrite.get(USER_USERNAME).isOpen());
    editorService.contentUpdatedOutsideEditor(docId, "mary");

    onlyofficeEditorService.syncUsers(readBeforeWrite, new String[0]);

    assertEquals(OnlyofficeEditorServiceImpl.CONTENT_UPDATED_OUTSIDE_EDITOR,
                 rdbmsStorage().getConfigsByKey(staleKey).get(USER_USERNAME).getError());
    openInDocumentServer(USER_USERNAME, staleKey);
    assertTrue(onlyofficeEditorService.cachedEditorConfigStorage.getActiveConfigsByDocId(docId).isEmpty());
    node.remove();
  }

  /**
   * A save of a copy read before a content write, whose transaction straddles
   * the write's, keeps the write's close: the write waits for the save's row
   * lock, then closes the row the save wrote.
   */
  @Test
  public void testSaveStraddlingAContentWriteKeepsTheWritesClose() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Straddling Save Test.docx", "nt:file", "testContent", true);
    String docId = node.getUUID();
    String staleKey = openEditor(node, USER_USERNAME).getDocument().getKey();
    openInDocumentServer(USER_USERNAME, staleKey);
    Config readBeforeWrite = rdbmsStorage().getConfigsByKey(staleKey).get(USER_USERNAME);
    readBeforeWrite.closed();

    ExoContainer container = getContainer();
    EditorConfigDAO dao = container.getComponentInstanceOfType(EditorConfigDAO.class);
    java.util.concurrent.CountDownLatch saveRead = new java.util.concurrent.CountDownLatch(1);
    java.util.concurrent.CountDownLatch writeDone = new java.util.concurrent.CountDownLatch(1);
    EditorConfigDAO pausingDao = (EditorConfigDAO) java.lang.reflect.Proxy.newProxyInstance(
        EditorConfigDAO.class.getClassLoader(), new Class<?>[] { EditorConfigDAO.class }, (proxy, method, args) -> {
          Object result;
          try {
            result = method.invoke(dao, args);
          } catch (java.lang.reflect.InvocationTargetException e) {
            throw e.getCause();
          }
          if ("lockConfigUnlessClosedWith".equals(method.getName())) {
            // the write runs now: done unless it waits for this save's lock
            saveRead.countDown();
            writeDone.await(2, java.util.concurrent.TimeUnit.SECONDS);
          }
          return result;
        });
    Thread writer = new Thread(() -> {
      ExoContainerContext.setCurrentContainer(container);
      try {
        saveRead.await();
        editorService.contentUpdatedOutsideEditor(docId, "mary");
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      } finally {
        writeDone.countDown();
      }
    });
    writer.start();
    new RDBMSEditorConfigStorageImpl(pausingDao).saveConfig(staleKey, readBeforeWrite, false);
    writer.join(10000);

    assertFalse(writer.isAlive());
    // read the row as a later request does, not the entity this thread's save left
    container.getComponentInstanceOfType(org.exoplatform.commons.persistence.impl.EntityManagerService.class)
             .getEntityManager()
             .clear();
    assertEquals(OnlyofficeEditorServiceImpl.CONTENT_UPDATED_OUTSIDE_EDITOR,
                 rdbmsStorage().getConfigsByKey(staleKey).get(USER_USERNAME).getError());
    node.remove();
  }

  /**
   * A save of a copy read before a content write that waits on the write's
   * uncommitted close keeps it: once the write commits, the save finds the
   * row closed by the write.
   */
  @Test
  public void testSaveWaitingOnAContentWriteKeepsTheWritesClose() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Waiting Save Test.docx", "nt:file", "testContent", true);
    String staleKey = openEditor(node, USER_USERNAME).getDocument().getKey();
    openInDocumentServer(USER_USERNAME, staleKey);
    Config readBeforeWrite = rdbmsStorage().getConfigsByKey(staleKey).get(USER_USERNAME);
    readBeforeWrite.closed();
    Config closedByWrite = rdbmsStorage().getConfigsByKey(staleKey).get(USER_USERNAME);
    closedByWrite.setError(OnlyofficeEditorServiceImpl.CONTENT_UPDATED_OUTSIDE_EDITOR);
    closedByWrite.setClosedTime(System.currentTimeMillis());
    closedByWrite.closed();

    ExoContainer container = getContainer();
    EditorConfigDAO dao = container.getComponentInstanceOfType(EditorConfigDAO.class);
    org.exoplatform.commons.persistence.impl.EntityManagerService entityManagerService =
        container.getComponentInstanceOfType(org.exoplatform.commons.persistence.impl.EntityManagerService.class);
    java.util.concurrent.CountDownLatch writeFlushed = new java.util.concurrent.CountDownLatch(1);
    java.util.concurrent.CountDownLatch saveDone = new java.util.concurrent.CountDownLatch(1);
    EditorConfigDAO pausingDao = (EditorConfigDAO) java.lang.reflect.Proxy.newProxyInstance(
        EditorConfigDAO.class.getClassLoader(), new Class<?>[] { EditorConfigDAO.class }, (proxy, method, args) -> {
          Object result;
          try {
            result = method.invoke(dao, args);
          } catch (java.lang.reflect.InvocationTargetException e) {
            throw e.getCause();
          }
          if ("update".equals(method.getName())) {
            // the write's close is in the row, uncommitted: the save runs now
            entityManagerService.getEntityManager().flush();
            writeFlushed.countDown();
            saveDone.await(2, java.util.concurrent.TimeUnit.SECONDS);
          }
          return result;
        });
    Thread saver = new Thread(() -> {
      ExoContainerContext.setCurrentContainer(container);
      try {
        writeFlushed.await();
        rdbmsStorage().saveConfig(staleKey, readBeforeWrite, false);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      } finally {
        saveDone.countDown();
      }
    });
    saver.start();
    new RDBMSEditorConfigStorageImpl(pausingDao).saveConfig(staleKey, closedByWrite, false);
    saver.join(10000);

    assertFalse(saver.isAlive());
    // read the row as a later request does, not the entity this thread's write left
    entityManagerService.getEntityManager().clear();
    assertEquals(OnlyofficeEditorServiceImpl.CONTENT_UPDATED_OUTSIDE_EDITOR,
                 rdbmsStorage().getConfigsByKey(staleKey).get(USER_USERNAME).getError());
    node.remove();
  }

  /**
   * The Document Server's final save of a session that a content write
   * superseded goes to the version history: the head stays the written
   * content, and the session opened after the write stays open.
   */
  @Test
  public void testSaveOfASupersededSessionGoesToTheHistoryAndKeepsTheWrittenHead() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createResourceDocument("Superseded Save Test.docx");
    String docId = node.getUUID();
    String supersededKey = openEditor(node, USER_USERNAME).getDocument().getKey();
    openInDocumentServer(USER_USERNAME, supersededKey);
    Calendar uploadTime = Calendar.getInstance();
    uploadTime.add(Calendar.MINUTE, 1);
    node.getNode("jcr:content").setProperty("jcr:data", new java.io.ByteArrayInputStream("uploaded content".getBytes()));
    node.getNode("jcr:content").setProperty("exo:dateModified", uploadTime);
    node.setProperty("exo:lastModifier", "mary");
    node.setProperty("exo:lastModifiedDate", uploadTime);
    node.save();
    assertEquals(OnlyofficeEditorServiceImpl.CONTENT_UPDATED_OUTSIDE_EDITOR,
                 rdbmsStorage().getConfigsByKey(supersededKey).get(USER_USERNAME).getError());
    String newerKey = openEditor(node, "root").getDocument().getKey();
    openInDocumentServer("root", newerKey);
    org.junit.Assert.assertNotEquals(supersededKey, newerKey);

    AtomicReference<DocumentStatus> notified = new AtomicReference<>();
    OnlyofficeEditorListener notifiedListener = outsideWriteListener(docId, notified);
    editorService.addListener(notifiedListener);
    try {
      saveAsDocumentServer(editorService, supersededKey, "superseded session's edits");
    } finally {
      editorService.removeListener(notifiedListener);
    }

    node.refresh(false);
    assertEquals("uploaded content",
                 new String(node.getNode("jcr:content").getProperty("jcr:data").getStream().readAllBytes()));
    Config newer = rdbmsStorage().getConfigsByKey(newerKey).get("root");
    assertFalse(newer.isClosed());
    assertNull(newer.getError());
    assertNull(notified.get());
    java.util.List<String> versionContents = new java.util.ArrayList<>();
    javax.jcr.version.VersionIterator versions = node.getVersionHistory().getAllVersions();
    while (versions.hasNext()) {
      javax.jcr.version.Version version = versions.nextVersion();
      if (version.hasNode("jcr:frozenNode/jcr:content")) {
        versionContents.add(new String(version.getNode("jcr:frozenNode/jcr:content").getProperty("jcr:data").getStream().readAllBytes()));
      }
    }
    assertTrue(versionContents.toString(), versionContents.contains("superseded session's edits"));
    assertEquals("uploaded content", versionContents.get(versionContents.size() - 1));
    // the written-back head keeps its author and date
    assertEquals("mary", node.getProperty("exo:lastModifier").getString());
    assertEquals(uploadTime.getTimeInMillis(), node.getProperty("exo:lastModifiedDate").getDate().getTimeInMillis());
    node.remove();
  }

  /**
   * A superseded session's final save on a document with no version history
   * is a write as any other: it stays the head and closes the session opened
   * after the first write, whose editors are told.
   */
  @Test
  public void testSaveOfASupersededSessionOfANonVersionableDocumentStaysTheHead() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createResourceDocument("Superseded Unversioned Test.docx", false);
    assertFalse(node.isNodeType("mix:versionable"));
    assertSupersededSaveClosesTheNewerSession(node, editorService, "superseded session's edits");
  }

  /**
   * A superseded session's final save whose version fails after its content
   * is saved stays the head: the session opened after the first write is
   * closed, whose editors are told.
   */
  @Test
  public void testSaveOfASupersededSessionFailingAfterItsContentIsSavedClosesTheNewerSession() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createResourceDocument("Superseded Version Failure Test.docx");
    OnlyofficeEditorServiceImpl failingVersion = org.mockito.Mockito.spy(onlyofficeEditorService);
    org.mockito.Mockito.doThrow(new javax.jcr.RepositoryException("version failed")).when(failingVersion).checkout(any());
    assertSupersededSaveClosesTheNewerSession(node, failingVersion, "superseded session's edits");
  }

  /**
   * A superseded session's final save that fails after the head is written
   * back, before its version is made: the session opened after the first write
   * is closed, whose editors reload the head.
   */
  @Test
  public void testSaveOfASupersededSessionFailingAfterTheHeadIsWrittenBackClosesTheNewerSession() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createResourceDocument("Superseded Write Back Failure Test.docx");
    OnlyofficeEditorServiceImpl failingWriteBack = org.mockito.Mockito.spy(onlyofficeEditorService);
    // the save's own version passes; the written-back head's fails
    org.mockito.Mockito.doCallRealMethod()
                       .doThrow(new javax.jcr.RepositoryException("version failed"))
                       .when(failingWriteBack)
                       .checkout(any());
    assertSupersededSaveClosesTheNewerSession(node, failingWriteBack, "uploaded content");
  }

  /**
   * A superseded session's save whose content save fails changes no content:
   * the session opened after the first write stays open.
   */
  @Test
  public void testSupersededSaveFailingBeforeItsContentIsSavedKeepsTheNewerSessionOpen() throws Exception {
    OnlyofficeEditorServiceImpl failingSave = org.mockito.Mockito.spy(onlyofficeEditorService);
    org.mockito.Mockito.doThrow(new javax.jcr.RepositoryException("save failed"))
                       .when(failingSave)
                       .saveContent(any(), any(), any(), any());
    assertFailedSupersededSaveKeepsTheNewerSessionOpen("Superseded Early Failure Test.docx", failingSave);
  }

  /**
   * A superseded session's save failing on an unexpected error before its
   * content is saved changes no content: the newer session stays open.
   */
  @Test
  public void testSupersededSaveFailingUnexpectedlyBeforeItsContentIsSavedKeepsTheNewerSessionOpen() throws Exception {
    OnlyofficeEditorServiceImpl failingSave = org.mockito.Mockito.spy(onlyofficeEditorService);
    org.mockito.Mockito.doThrow(new IllegalStateException("unexpected"))
                       .when(failingSave)
                       .saveContent(any(), any(), any(), any());
    assertFailedSupersededSaveKeepsTheNewerSessionOpen("Superseded Unexpected Failure Test.docx", failingSave);
  }

  private void assertFailedSupersededSaveKeepsTheNewerSessionOpen(String title, OnlyofficeEditorService saving) throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createResourceDocument(title);
    String supersededKey = openEditor(node, USER_USERNAME).getDocument().getKey();
    openInDocumentServer(USER_USERNAME, supersededKey);
    node.getNode("jcr:content").setProperty("jcr:data", new java.io.ByteArrayInputStream("uploaded content".getBytes()));
    node.save();
    String newerKey = openEditor(node, "root").getDocument().getKey();
    openInDocumentServer("root", newerKey);

    saveAsDocumentServer(saving, supersededKey, "superseded session's edits");

    node.refresh(false);
    assertEquals("uploaded content", new String(node.getNode("jcr:content").getProperty("jcr:data").getStream().readAllBytes()));
    Config newer = rdbmsStorage().getConfigsByKey(newerKey).get("root");
    assertFalse(newer.isClosed());
    assertNull(newer.getError());
    node.remove();
  }

  /**
   * A superseded session's save that names a co-editor who left before the
   * write goes to the history: the key, not the co-editor's row, is superseded.
   */
  @Test
  public void testSaveOfASupersededSessionNamingACoEditorWhoLeftGoesToTheHistory() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createResourceDocument("Superseded Co-Editor Test.docx");
    // mary co-edits: she may write the document
    ((NodeImpl) node).setPermission("mary", PermissionType.ALL);
    node.save();
    String supersededKey = openEditor(node, USER_USERNAME).getDocument().getKey();
    assertEquals(supersededKey, openEditor(node, "mary").getDocument().getKey());
    editorService.updateDocument(new DocumentStatus.Builder().status(1L)
                                                             .users(new String[] { USER_USERNAME, "mary" })
                                                             .userId(USER_USERNAME)
                                                             .key(supersededKey)
                                                             .build());
    // mary leaves before the write
    openInDocumentServer(USER_USERNAME, supersededKey);
    assertTrue(rdbmsStorage().getConfigsByKey(supersededKey).get("mary").isClosed());
    node.getNode("jcr:content").setProperty("jcr:data", new java.io.ByteArrayInputStream("uploaded content".getBytes()));
    node.save();
    assertNull(rdbmsStorage().getConfigsByKey(supersededKey).get("mary").getError());
    String newerKey = openEditor(node, "root").getDocument().getKey();
    openInDocumentServer("root", newerKey);

    saveAsDocumentServer(editorService, supersededKey, "superseded session's edits", 2L, "mary");

    node.refresh(false);
    assertEquals("uploaded content", new String(node.getNode("jcr:content").getProperty("jcr:data").getStream().readAllBytes()));
    Config newer = rdbmsStorage().getConfigsByKey(newerKey).get("root");
    assertFalse(newer.isClosed());
    assertNull(newer.getError());
    java.util.List<String> versionContents = new java.util.ArrayList<>();
    javax.jcr.version.VersionIterator versions = node.getVersionHistory().getAllVersions();
    while (versions.hasNext()) {
      javax.jcr.version.Version version = versions.nextVersion();
      if (version.hasNode("jcr:frozenNode/jcr:content")) {
        versionContents.add(new String(version.getNode("jcr:frozenNode/jcr:content").getProperty("jcr:data").getStream().readAllBytes()));
      }
    }
    assertTrue(versionContents.toString(), versionContents.contains("superseded session's edits"));
    node.remove();
  }

  /**
   * A session opened while a superseded session's save holds the head may
   * have loaded the save's content: the written-back head closes it.
   */
  @Test
  public void testSessionOpenedDuringASupersededSaveIsClosedByTheWriteBack() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createResourceDocument("Superseded Window Test.docx");
    String supersededKey = openEditor(node, USER_USERNAME).getDocument().getKey();
    openInDocumentServer(USER_USERNAME, supersededKey);
    node.getNode("jcr:content").setProperty("jcr:data", new java.io.ByteArrayInputStream("uploaded content".getBytes()));
    node.save();
    String keptKey = openEditor(node, "root").getDocument().getKey();
    openInDocumentServer("root", keptKey);
    AtomicReference<String> windowKey = new AtomicReference<>();
    OnlyofficeEditorServiceImpl openingMeanwhile = org.mockito.Mockito.spy(onlyofficeEditorService);
    org.mockito.Mockito.doAnswer(invocation -> {
      invocation.callRealMethod();
      windowKey.set(storeUnopenedConversionConfig(node, "mary"));
      return null;
    }).when(openingMeanwhile).saveContent(any(), any(), any(), any());

    saveAsDocumentServer(openingMeanwhile, supersededKey, "superseded session's edits");

    Config windowConfig = rdbmsStorage().getConfigsByKey(windowKey.get()).get("mary");
    assertTrue(windowConfig.isClosed());
    assertEquals(OnlyofficeEditorServiceImpl.CONTENT_UPDATED_OUTSIDE_EDITOR, windowConfig.getError());
    assertFalse(rdbmsStorage().getConfigsByKey(keptKey).get("root").isClosed());
    node.remove();
  }

  /**
   * The head's copy kept during a superseded session's save holds the head's
   * content and is readable by the server's user only.
   */
  @Test
  public void testHeadCopyIsReadableByItsOwnerOnly() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createResourceDocument("Head Copy Test.docx");
    java.nio.file.Path copy = onlyofficeEditorService.copyContent(node.getNode("jcr:content"));
    try {
      try (java.io.InputStream head = node.getNode("jcr:content").getProperty("jcr:data").getStream()) {
        org.junit.Assert.assertArrayEquals(head.readAllBytes(), java.nio.file.Files.readAllBytes(copy));
      }
      if (java.nio.file.FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
        assertEquals(java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"),
                     java.nio.file.Files.getPosixFilePermissions(copy));
      }
    } finally {
      java.nio.file.Files.deleteIfExists(copy);
    }
  }

  /**
   * A head's content that fails to read midway leaves no copy behind.
   */
  @Test
  public void testHeadCopyFailingMidwayIsDeleted() throws Exception {
    java.io.InputStream failing = new java.io.InputStream() {
      private int read;

      @Override
      public int read() throws java.io.IOException {
        if (read++ < 10) {
          return 'x';
        }
        throw new java.io.IOException("cut short");
      }
    };
    javax.jcr.Property data = org.mockito.Mockito.mock(javax.jcr.Property.class);
    org.mockito.Mockito.when(data.getStream()).thenReturn(failing);
    Node content = org.mockito.Mockito.mock(Node.class);
    org.mockito.Mockito.when(content.getProperty("jcr:data")).thenReturn(data);
    java.nio.file.Path tmp = java.nio.file.Paths.get(System.getProperty("java.io.tmpdir"));
    java.util.Set<java.nio.file.Path> before = headCopies(tmp);
    try {
      onlyofficeEditorService.copyContent(content);
      fail("the copy must fail");
    } catch (javax.jcr.RepositoryException expected) {
      assertEquals(before, headCopies(tmp));
    }
  }

  /**
   * A head's content whose stream fails to close, after it was read whole,
   * leaves no copy behind.
   */
  @Test
  public void testHeadCopyFailingToCloseIsDeleted() throws Exception {
    java.io.InputStream failingClose = new java.io.ByteArrayInputStream("content".getBytes()) {
      @Override
      public void close() throws java.io.IOException {
        throw new java.io.IOException("cannot close");
      }
    };
    javax.jcr.Property data = org.mockito.Mockito.mock(javax.jcr.Property.class);
    org.mockito.Mockito.when(data.getStream()).thenReturn(failingClose);
    Node content = org.mockito.Mockito.mock(Node.class);
    org.mockito.Mockito.when(content.getProperty("jcr:data")).thenReturn(data);
    java.nio.file.Path tmp = java.nio.file.Paths.get(System.getProperty("java.io.tmpdir"));
    java.util.Set<java.nio.file.Path> before = headCopies(tmp);
    try {
      onlyofficeEditorService.copyContent(content);
      fail("the copy must fail");
    } catch (javax.jcr.RepositoryException expected) {
      assertEquals(before, headCopies(tmp));
    }
  }

  private java.util.Set<java.nio.file.Path> headCopies(java.nio.file.Path dir) throws java.io.IOException {
    try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.list(dir)) {
      return files.filter(f -> f.getFileName().toString().startsWith("onlyoffice-head-"))
                  .collect(java.util.stream.Collectors.toSet());
    }
  }

  /**
   * A superseded session's final save with no content to download changes
   * nothing: the head keeps its author and versions, and the session opened
   * after the write stays open.
   */
  @Test
  public void testSaveWithoutContentOfASupersededSessionKeepsTheNewerSessionOpen() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createResourceDocument("Superseded No Content Test.docx");
    String supersededKey = openEditor(node, USER_USERNAME).getDocument().getKey();
    openInDocumentServer(USER_USERNAME, supersededKey);
    // the session has unsaved changes: its final save downloads with no URL
    editorService.setLastModifier(supersededKey, USER_USERNAME);
    node.getNode("jcr:content").setProperty("jcr:data", new java.io.ByteArrayInputStream("uploaded content".getBytes()));
    node.save();
    node.setProperty("exo:lastModifier", "mary");
    node.save();
    String newerKey = openEditor(node, "root").getDocument().getKey();
    openInDocumentServer("root", newerKey);
    long versionsBefore = node.getVersionHistory().getAllVersions().getSize();

    editorService.updateDocument(new DocumentStatus.Builder().status(2L)
                                                             .users(new String[] { USER_USERNAME })
                                                             .userId(USER_USERNAME)
                                                             .key(supersededKey)
                                                             .build());

    node.refresh(false);
    assertEquals("uploaded content", new String(node.getNode("jcr:content").getProperty("jcr:data").getStream().readAllBytes()));
    assertEquals("mary", node.getProperty("exo:lastModifier").getString());
    assertEquals(versionsBefore, node.getVersionHistory().getAllVersions().getSize());
    Config newer = rdbmsStorage().getConfigsByKey(newerKey).get("root");
    assertFalse(newer.isClosed());
    assertNull(newer.getError());
    assertTrue(rdbmsStorage().getConfigsByKey(supersededKey).get(USER_USERNAME).isClosed());
    node.remove();
  }

  /**
   * A marked copy read before the content write that closed its row, saved
   * after it, keeps the write's close time: the retention counts from the
   * write.
   */
  @Test
  public void testMarkedCopySavedAfterTheWriteKeepsTheWritesCloseTime() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createResourceDocument("Marked Copy Close Time Test.docx");
    String key = openEditor(node, USER_USERNAME).getDocument().getKey();
    openInDocumentServer(USER_USERNAME, key);
    node.getNode("jcr:content").setProperty("jcr:data", new java.io.ByteArrayInputStream("uploaded content".getBytes()));
    node.save();
    org.exoplatform.commons.persistence.impl.EntityManagerService entityManagerService =
        getContainer().getComponentInstanceOfType(org.exoplatform.commons.persistence.impl.EntityManagerService.class);
    entityManagerService.getEntityManager().clear();
    Config written = rdbmsStorage().getConfigsByKey(key).get(USER_USERNAME);
    assertEquals(OnlyofficeEditorServiceImpl.CONTENT_UPDATED_OUTSIDE_EDITOR, written.getError());
    Long writeCloseTime = written.getClosedTime();
    // a copy closed before the write, refused its reopen and marked since
    Config staleCopy = rdbmsStorage().getConfigsByKey(key).get(USER_USERNAME);
    staleCopy.setClosedTime(writeCloseTime - 60000);

    rdbmsStorage().saveConfig(key, staleCopy, false);

    entityManagerService.getEntityManager().clear();
    assertEquals(writeCloseTime, rdbmsStorage().getConfigsByKey(key).get(USER_USERNAME).getClosedTime());
    node.remove();
  }

  /**
   * A superseded session's forced save goes to the history as its final save
   * does: the head stays the written content and the newer session stays open.
   */
  @Test
  public void testForcedSaveOfASupersededSessionGoesToTheHistory() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createResourceDocument("Superseded Forced Save Test.docx");
    String supersededKey = openEditor(node, USER_USERNAME).getDocument().getKey();
    openInDocumentServer(USER_USERNAME, supersededKey);
    node.getNode("jcr:content").setProperty("jcr:data", new java.io.ByteArrayInputStream("uploaded content".getBytes()));
    node.save();
    String newerKey = openEditor(node, "root").getDocument().getKey();
    openInDocumentServer("root", newerKey);

    saveAsDocumentServer(editorService, supersededKey, "superseded session's edits", 6L);

    node.refresh(false);
    assertEquals("uploaded content", new String(node.getNode("jcr:content").getProperty("jcr:data").getStream().readAllBytes()));
    assertFalse(rdbmsStorage().getConfigsByKey(newerKey).get("root").isClosed());
    java.util.List<String> versionContents = new java.util.ArrayList<>();
    javax.jcr.version.VersionIterator versions = node.getVersionHistory().getAllVersions();
    while (versions.hasNext()) {
      javax.jcr.version.Version version = versions.nextVersion();
      if (version.hasNode("jcr:frozenNode/jcr:content")) {
        versionContents.add(new String(version.getNode("jcr:frozenNode/jcr:content").getProperty("jcr:data").getStream().readAllBytes()));
      }
    }
    assertTrue(versionContents.toString(), versionContents.contains("superseded session's edits"));
    node.remove();
  }

  /**
   * A failure after a superseded session's save has written the head back
   * leaves the session opened after the first write open: it holds the head.
   */
  @Test
  public void testFailureAfterTheHeadIsWrittenBackKeepsTheNewerSessionOpen() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createResourceDocument("Superseded Late Failure Test.docx");
    String supersededKey = openEditor(node, USER_USERNAME).getDocument().getKey();
    openInDocumentServer(USER_USERNAME, supersededKey);
    node.getNode("jcr:content").setProperty("jcr:data", new java.io.ByteArrayInputStream("uploaded content".getBytes()));
    node.save();
    String newerKey = openEditor(node, "root").getDocument().getKey();
    openInDocumentServer("root", newerKey);
    OnlyofficeEditorServiceImpl failingAfterSave = org.mockito.Mockito.spy(onlyofficeEditorService);
    org.mockito.Mockito.doThrow(new IllegalStateException("listener failed")).when(failingAfterSave).fireSaved(any());

    saveAsDocumentServer(failingAfterSave, supersededKey, "superseded session's edits");

    node.refresh(false);
    assertEquals("uploaded content", new String(node.getNode("jcr:content").getProperty("jcr:data").getStream().readAllBytes()));
    Config newer = rdbmsStorage().getConfigsByKey(newerKey).get("root");
    assertFalse(newer.isClosed());
    assertNull(newer.getError());
    node.remove();
  }

  /**
   * A superseded session's final save whose head cannot be copied is a write
   * as any other: it stays the head and closes the session opened after the
   * first write.
   */
  @Test
  public void testSaveOfASupersededSessionWhoseHeadCannotBeCopiedStaysTheHead() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createResourceDocument("Superseded Copy Test.docx");
    OnlyofficeEditorServiceImpl failingCopy = org.mockito.Mockito.spy(onlyofficeEditorService);
    org.mockito.Mockito.doThrow(new javax.jcr.RepositoryException("copy failed")).when(failingCopy).copyContent(any());
    assertSupersededSaveClosesTheNewerSession(node, failingCopy, "superseded session's edits");
  }

  private void assertSupersededSaveClosesTheNewerSession(Node node,
                                                         OnlyofficeEditorService saving,
                                                         String expectedHead) throws Exception {
    String docId = node.getUUID();
    String supersededKey = openEditor(node, USER_USERNAME).getDocument().getKey();
    openInDocumentServer(USER_USERNAME, supersededKey);
    node.getNode("jcr:content").setProperty("jcr:data", new java.io.ByteArrayInputStream("uploaded content".getBytes()));
    node.save();
    String newerKey = openEditor(node, "root").getDocument().getKey();
    openInDocumentServer("root", newerKey);

    AtomicReference<DocumentStatus> notified = new AtomicReference<>();
    OnlyofficeEditorListener notifiedListener = outsideWriteListener(docId, notified);
    editorService.addListener(notifiedListener);
    try {
      saveAsDocumentServer(saving, supersededKey, "superseded session's edits");
    } finally {
      editorService.removeListener(notifiedListener);
    }

    node.refresh(false);
    assertEquals(expectedHead, new String(node.getNode("jcr:content").getProperty("jcr:data").getStream().readAllBytes()));
    Config newer = rdbmsStorage().getConfigsByKey(newerKey).get("root");
    assertTrue(newer.isClosed());
    assertEquals(OnlyofficeEditorServiceImpl.CONTENT_UPDATED_OUTSIDE_EDITOR, newer.getError());
    assertEquals(supersededKey, notified.get().getKey());
    node.remove();
  }

  /**
   * Sends the Document Server's final save of a key, its content served by a
   * local HTTP server.
   */
  private void saveAsDocumentServer(OnlyofficeEditorService saving, String key, String content) throws Exception {
    saveAsDocumentServer(saving, key, content, 2L);
  }

  /**
   * Sends a Document Server save of a key with a status code, its content
   * served by a local HTTP server.
   */
  private void saveAsDocumentServer(OnlyofficeEditorService saving, String key, String content, long statusCode) throws Exception {
    saveAsDocumentServer(saving, key, content, statusCode, USER_USERNAME);
  }

  /**
   * Sends a Document Server save of a key with a status code, naming a user,
   * its content served by a local HTTP server.
   */
  private void saveAsDocumentServer(OnlyofficeEditorService saving,
                                    String key,
                                    String content,
                                    long statusCode,
                                    String userId) throws Exception {
    com.sun.net.httpserver.HttpServer contentServer = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
    byte[] savedContent = content.getBytes();
    contentServer.createContext("/saved", exchange -> {
      exchange.sendResponseHeaders(200, savedContent.length);
      exchange.getResponseBody().write(savedContent);
      exchange.close();
    });
    contentServer.start();
    try {
      saving.updateDocument(new DocumentStatus.Builder().status(statusCode)
                                                        .users(new String[] { userId })
                                                        .userId(userId)
                                                        .url("http://127.0.0.1:" + contentServer.getAddress().getPort() + "/saved")
                                                        .key(key)
                                                        .build());
    } finally {
      contentServer.stop(0);
    }
  }

  /**
   * A version restore re-creates the content rather than setting it: it closes
   * the editor sessions of the document as a write does.
   */
  @Test
  public void testRestoredVersionClosesTheEditorSessions() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createResourceDocument("Restore Test.docx");
    javax.jcr.version.Version firstVersion = node.checkin();
    node.checkout();
    node.getNode("jcr:content").setProperty("jcr:data", new java.io.ByteArrayInputStream("secondContent".getBytes()));
    node.save();
    String staleKey = openEditor(node, USER_USERNAME).getDocument().getKey();
    openInDocumentServer(USER_USERNAME, staleKey);

    node.restore(firstVersion, true);

    Config staleConfig = rdbmsStorage().getConfigsByKey(staleKey).get(USER_USERNAME);
    assertTrue(staleConfig.isClosed());
    assertEquals(OnlyofficeEditorServiceImpl.CONTENT_UPDATED_OUTSIDE_EDITOR, staleConfig.getError());
    node.checkout();
    org.junit.Assert.assertNotEquals(staleKey, openEditor(node, USER_USERNAME).getDocument().getKey());
    node.remove();
  }

  /**
   * The active configs are read one per user: a user's older active config,
   * hidden by a newer one, is closed too.
   */
  @Test
  public void testContentUpdatedOutsideEditorClosesHiddenConfigsOfAUser() throws Exception {
    startSessionAs(USER_USERNAME);
    Node node = createDocument("Hidden Config Test.docx", "nt:file", "testContent", true);
    String docId = node.getUUID();
    String editingKey = openEditor(node, USER_USERNAME).getDocument().getKey();
    openInDocumentServer(USER_USERNAME, editingKey);
    String newerKey = storeUnopenedConversionConfig(node, USER_USERNAME);
    assertEquals(newerKey,
                 onlyofficeEditorService.cachedEditorConfigStorage.getActiveConfigsByDocId(docId)
                                                                  .get(USER_USERNAME)
                                                                  .getDocument()
                                                                  .getKey());

    editorService.contentUpdatedOutsideEditor(docId, "mary");

    assertTrue(onlyofficeEditorService.cachedEditorConfigStorage.getActiveConfigsByDocId(docId).isEmpty());
    assertTrue(rdbmsStorage().getConfigsByKey(editingKey).get(USER_USERNAME).isClosed());
    assertTrue(rdbmsStorage().getConfigsByKey(newerKey).get(USER_USERNAME).isClosed());
    node.remove();
  }

  /**
   * Creates a document whose content node is an nt:resource, as Documents
   * stores it: the content writes the service observes are on nt:resource.
   */
  private Node createResourceDocument(String title) throws Exception {
    return createResourceDocument(title, true);
  }

  private Node createResourceDocument(String title, boolean versionable) throws Exception {
    startSessionAs("root");
    NodeImpl rootNode = (NodeImpl) session.getRootNode();
    rootNode.setPermission(USER_USERNAME, new String[] { PermissionType.ADD_NODE, PermissionType.SET_PROPERTY });
    NodeImpl node = (NodeImpl) rootNode.addNode(title, "nt:file");
    node.addMixin("exo:privilegeable");
    node.addMixin("exo:activityInfo");
    node.addMixin("exo:datetime");
    node.addMixin("exo:modify");
    node.addMixin("exo:sortable");
    node.setProperty("exo:activityId", Calendar.getInstance());
    node.setProperty("exo:dateModified", Calendar.getInstance());
    node.setProperty("exo:lastModifier", USER_USERNAME);
    node.setProperty("exo:lastModifiedDate", Calendar.getInstance());
    Node contentNode = node.addNode("jcr:content", "nt:resource");
    contentNode.addMixin("exo:datetime");
    contentNode.setProperty("jcr:mimeType", "application/vnd.oasis.opendocument.text");
    contentNode.setProperty("jcr:lastModified", Calendar.getInstance());
    contentNode.setProperty("jcr:data", "testContent");
    contentNode.setProperty("exo:dateCreated", Calendar.getInstance());
    contentNode.setProperty("exo:dateModified", Calendar.getInstance());
    node.addMixin("mix:referenceable");
    if (versionable) {
      node.addMixin("mix:versionable");
    }
    rootNode.getSession().save();
    startSessionAs(USER_USERNAME);
    return node;
  }

  private OnlyofficeEditorListener outsideWriteListener(String docId, AtomicReference<DocumentStatus> notified) {
    return new OnlyofficeEditorListener() {
      @Override
      public void onContentUpdatedOutsideEditor(DocumentStatus status) {
        if (docId.equals(status.getConfig().getDocId())) {
          notified.set(status);
        }
      }

      @Override
      public void onCreate(DocumentStatus status) {
        // Nothing
      }

      @Override
      public void onGet(DocumentStatus status) {
        // Nothing
      }

      @Override
      public void onJoined(DocumentStatus status) {
        // Nothing
      }

      @Override
      public void onLeaved(DocumentStatus status) {
        // Nothing
      }

      @Override
      public void onSaved(DocumentStatus status) {
        // Nothing
      }

      @Override
      public void onError(DocumentStatus status) {
        // Nothing
      }
    };
  }

  private Config openEditor(Node node, String userId) throws Exception {
    return editorService.createEditor("http", "127.0.0.1", 8080, userId, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);
  }

  private void openInDocumentServer(String userId, String key) throws Exception {
    editorService.updateDocument(new DocumentStatus.Builder().status(1L)
                                                             .users(new String[] { userId })
                                                             .userId(userId)
                                                             .key(key)
                                                             .build());
  }

  /**
   * An anonymous visitor of a public site opens a document in view mode: the
   * portlet passes no user, the viewer is created and the visitor gets no
   * document location to browse.
   */
  @Test
  public void testCreateViewerForAnonymousVisitor() throws Exception {
    // Given
    Node node = createDocument("Anonymous Document.docx", "nt:file", "testContent", false);
    assertTrue(node.getPath().startsWith("/Users"));
    String parentPath = node.getParent().getPath();
    startAnonymousSession();

    // When
    Config config = editorService.createViewer("http", "127.0.0.1", 8080, null, null, node.getUUID());

    // Then
    assertNotNull(config);
    assertEquals(OnlyofficeEditorService.VIEW_MODE, config.getEditorConfig().getMode());
    assertFalse(config.getEditorConfig().isCanAccessDocumentLocation());
    // the visitor copy, as the viewer answers it, names no parent folder of the document
    assertFalse(config.forVisitor().toJSON().contains(parentPath));
    node.remove();
  }

  /**
   * A user opens in view mode a document of their own personal drive, which
   * grants a read right to them and to no other user, and still gets its
   * document location.
   */
  @Test
  public void testCreateViewerForUserKeepsDocumentLocation() throws Exception {
    // Given
    NodeImpl node = createDocument("User Document.docx", "nt:file", "testContent", false);
    String privateFolderPath = "/Users/j___/jo___/joh___/" + USER_USERNAME + "/Private";
    Node privateFolder = session.getRootNode();
    for (String segment : privateFolderPath.substring(1).split("/")) {
      privateFolder = privateFolder.hasNode(segment) ? privateFolder.getNode(segment)
                                                     : privateFolder.addNode(segment, "nt:folder");
    }
    session.save();
    session.move(node.getPath(), privateFolderPath + "/" + node.getName());
    session.save();
    node = (NodeImpl) session.getNodeByUUID(node.getUUID());
    assertEquals(privateFolderPath + "/" + node.getName(), node.getPath());
    node.setPermissions(Map.of(USER_USERNAME, new String[] { PermissionType.READ }));
    node.save();
    assertTrue(node.getACL().getPermissions(IdentityConstants.ANY).isEmpty());
    startSessionAs(USER_USERNAME);

    // When
    Config config = editorService.createViewer("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID());

    // Then
    assertNotNull(config);
    assertTrue(config.getEditorConfig().isCanAccessDocumentLocation());
    node.remove();
  }

  /**
   * A user who holds a read right on a document of another user's personal
   * drive, by a direct share, is not given its location.
   */
  @Test
  public void testDocumentLocationNotGivenForDirectShareInAnotherUserDrive() throws Exception {
    // Given
    NodeImpl node = documentIn("/Users/o___/ow___/owner/Private/Folder", "Shared Document.docx");
    node.setPermissions(Map.of(USER_USERNAME, new String[] { PermissionType.READ }));
    node.save();

    // When
    boolean canAccess = onlyofficeEditorService.canAccessDocumentLocation(node, USER_USERNAME);

    // Then
    assertFalse(canAccess);
    node.remove();
  }

  /**
   * A user is not given the location of a public document of another user's
   * personal drive.
   */
  @Test
  public void testDocumentLocationNotGivenForPublicDocumentInAnotherUserDrive() throws Exception {
    // Given
    NodeImpl node = documentIn("/Users/o___/ow___/owner/Public", "Public Document.docx");
    node.setPermissions(Map.of(IdentityConstants.ANY, new String[] { PermissionType.READ }));
    node.save();

    // When
    boolean canAccess = onlyofficeEditorService.canAccessDocumentLocation(node, USER_USERNAME);

    // Then
    assertFalse(canAccess);
    node.remove();
  }

  /**
   * The owner of a personal drive is given the location of a document in it.
   */
  @Test
  public void testDocumentLocationGivenToOwnerOfPersonalDrive() throws Exception {
    // Given
    NodeImpl node = documentIn("/Users/j___/jo___/joh___/" + USER_USERNAME + "/Private/Folder", "Own Document.docx");

    // When
    boolean canAccess = onlyofficeEditorService.canAccessDocumentLocation(node, USER_USERNAME);

    // Then
    assertTrue(canAccess);
    node.remove();
  }

  /**
   * A member of the space is given the location of a document in its drive,
   * and a user who is not a member is not, whatever right the document grants
   * to the user.
   */
  @Test
  public void testDocumentLocationGivenOnlyToMemberOfSpace() throws Exception {
    // Given
    NodeImpl node = documentIn("/Groups/spaces/team/Documents/Folder", "Space Document.docx");
    node.setPermissions(Map.of(USER_USERNAME, new String[] { PermissionType.READ }));
    node.save();
    Space space = Mockito.mock(Space.class);
    SpaceService spaceService = Mockito.mock(SpaceService.class);
    Mockito.when(spaceService.getSpaceByPrettyName("team")).thenReturn(space);
    Mockito.when(spaceService.isMember(space, USER_USERNAME)).thenReturn(false);
    Mockito.when(spaceService.isMember(space, "member")).thenReturn(true);
    SpaceService initialSpaceService = onlyofficeEditorService.spaceService;
    setSpaceService(spaceService);
    try {
      // When
      boolean canAccessAsMember = onlyofficeEditorService.canAccessDocumentLocation(node, "member");
      boolean canAccessAsOther = onlyofficeEditorService.canAccessDocumentLocation(node, USER_USERNAME);

      // Then
      assertTrue(canAccessAsMember);
      assertFalse(canAccessAsOther);
    } finally {
      setSpaceService(initialSpaceService);
      node.remove();
    }
  }

  /**
   * A member of a group is given the location of a document in the group's
   * drive, and a user who is not a member is not, whatever right the document
   * grants to the user.
   */
  @Test
  public void testDocumentLocationGivenOnlyToMemberOfGroupDrive() throws Exception {
    // Given
    NodeImpl node = documentIn("/Groups/platform/users/Documents/Folder", "Group Document.docx");
    node.setPermissions(Map.of("outsider", new String[] { PermissionType.READ }));
    node.save();

    try {
      // When
      boolean canAccessAsMember = onlyofficeEditorService.canAccessDocumentLocation(node, USER_USERNAME);
      boolean canAccessAsOther = onlyofficeEditorService.canAccessDocumentLocation(node, "outsider");

      // Then
      assertTrue(canAccessAsMember);
      assertFalse(canAccessAsOther);
    } finally {
      node.remove();
    }
  }

  /**
   * The member of a group is not given the location of a document of another
   * group's drive, nor of a document of the group's node that is outside its
   * drive.
   */
  @Test
  public void testDocumentLocationNotGivenOutsideOwnGroupDrive() throws Exception {
    // Given
    NodeImpl otherGroupDocument = documentIn("/Groups/platform/otherteam/Documents", "Other Team Document.docx");
    NodeImpl outsideDriveDocument = documentIn("/Groups/platform/users/ApplicationData", "Data Document.docx");

    try {
      // When
      boolean canAccessOtherGroup = onlyofficeEditorService.canAccessDocumentLocation(otherGroupDocument, USER_USERNAME);
      boolean canAccessOutsideDrive = onlyofficeEditorService.canAccessDocumentLocation(outsideDriveDocument, USER_USERNAME);

      // Then
      assertFalse(canAccessOtherGroup);
      assertFalse(canAccessOutsideDrive);
    } finally {
      otherGroupDocument.remove();
      outsideDriveDocument.remove();
    }
  }

  /**
   * A document under folders of a group drive, one of them named Documents, is
   * in the drive of the group whose node holds the first Documents folder: a
   * member of that group is given its location.
   */
  @Test
  public void testDocumentLocationOfGroupDriveIsTheDriveOfTheFirstDocumentsFolder() throws Exception {
    // Given
    NodeImpl node = documentIn("/Groups/platform/users/Documents/team/Documents", "Nested Document.docx");

    try {
      // When
      boolean canAccessAsMember = onlyofficeEditorService.canAccessDocumentLocation(node, USER_USERNAME);

      // Then
      assertTrue(canAccessAsMember);
    } finally {
      node.remove();
    }
  }

  /**
   * A user who can read a document downloads its content by the id of the
   * document.
   */
  @Test
  public void testDownloadByIdGivesContentToReader() throws Exception {
    // Given
    NodeImpl node = createDocument("Download Document.docx", "nt:file", "testContent", false);
    node.setPermissions(Map.of(USER_USERNAME, new String[] { PermissionType.READ }));
    node.save();
    String workspace = session.getWorkspace().getName();
    startSessionAs(USER_USERNAME);

    // When
    javax.ws.rs.core.Response response = new org.exoplatform.onlyoffice.rest.EditorService(editorService).download(workspace,
                                                                                                                  node.getUUID());

    // Then
    assertEquals(200, response.getStatus());
    assertEquals("testContent", new String(((java.io.InputStream) response.getEntity()).readAllBytes()));
    assertEquals("application/vnd.oasis.opendocument.text", String.valueOf(response.getMetadata().getFirst("Content-Type")));
    javax.ws.rs.core.CacheControl cacheControl = (javax.ws.rs.core.CacheControl) response.getMetadata().getFirst("Cache-Control");
    assertTrue(cacheControl.isNoStore() && cacheControl.isPrivate());
    assertTrue(String.valueOf(response.getMetadata().getFirst("Content-Disposition")).contains("Download%20Document.docx"));
    startSessionAs("root");
    node.remove();
  }

  /**
   * A user who cannot read a document is answered as if the document did not
   * exist, whatever the reader the request is built for.
   */
  @Test
  public void testDownloadByIdIsNotFoundForUserWhoCannotRead() throws Exception {
    // Given
    NodeImpl node = createDocument("Hidden Document.docx", "nt:file", "testContent", false);
    node.setPermissions(Map.of("someone-else", new String[] { PermissionType.READ }));
    node.save();
    String workspace = session.getWorkspace().getName();
    startSessionAs(USER_USERNAME);

    // When
    javax.ws.rs.core.Response response = new org.exoplatform.onlyoffice.rest.EditorService(editorService).download(workspace,
                                                                                                                  node.getUUID());

    // Then
    assertEquals(404, response.getStatus());
    assertEquals("{\"error\":\"Document not found\"}", response.getEntity());
    startSessionAs("root");
    node.remove();
  }

  /**
   * A visitor without an account downloads by its id a document anyone may
   * read, the one its viewer shows.
   */
  @Test
  public void testDownloadByIdGivesContentToVisitorWhenAnyoneMayRead() throws Exception {
    // Given
    NodeImpl node = createDocument("Public Document.docx", "nt:file", "publicContent", false);
    node.setPermissions(Map.of(IdentityConstants.ANY, new String[] { PermissionType.READ }));
    node.save();
    String workspace = session.getWorkspace().getName();
    startAnonymousSession();

    // When
    javax.ws.rs.core.Response response = new org.exoplatform.onlyoffice.rest.EditorService(editorService).download(workspace,
                                                                                                                  node.getUUID());

    // Then
    assertEquals(200, response.getStatus());
    assertEquals("publicContent", new String(((java.io.InputStream) response.getEntity()).readAllBytes()));
    startSessionAs("root");
    node.remove();
  }

  /**
   * A visitor without an account is answered as not found for a document that
   * only signed-in users may read, the same answer as for a missing document.
   */
  @Test
  public void testDownloadByIdIsNotFoundForVisitorWhenOnlyUsersMayRead() throws Exception {
    // Given
    NodeImpl node = createDocument("Users Document.docx", "nt:file", "usersContent", false);
    node.setPermissions(Map.of(USER_USERNAME, new String[] { PermissionType.READ }));
    node.save();
    String workspace = session.getWorkspace().getName();
    startAnonymousSession();

    // When
    javax.ws.rs.core.Response response = new org.exoplatform.onlyoffice.rest.EditorService(editorService).download(workspace,
                                                                                                                  node.getUUID());

    // Then
    assertEquals(404, response.getStatus());
    assertEquals("{\"error\":\"Document not found\"}", response.getEntity());
    startSessionAs("root");
    node.remove();
  }

  /**
   * A version the caller can read, of a document the caller cannot read, is
   * answered as not found: reading the live document is the access check of a
   * version download.
   */
  @Test
  public void testDownloadByIdOfReadableVersionIsNotFoundWhenItsDocumentIsNotReadable() throws Exception {
    // Given
    NodeImpl node = documentIn("/Users/o___/ow___/owner/Private/Folder", "Unreadable Document.docx");
    javax.jcr.version.Version version = node.checkin();
    node.checkout();
    String frozenId = ((NodeImpl) version.getNode("jcr:frozenNode")).getIdentifier();
    node.setPermissions(Map.of("someone-else", new String[] { PermissionType.READ }));
    node.save();
    String workspace = session.getWorkspace().getName();
    startSessionAs(USER_USERNAME);
    // the version itself is readable by the caller
    assertNotNull(session.getNodeByUUID(frozenId));

    // When
    javax.ws.rs.core.Response response = new org.exoplatform.onlyoffice.rest.EditorService(editorService).download(workspace,
                                                                                                                  frozenId);

    // Then
    assertEquals(404, response.getStatus());
    startSessionAs("root");
    node.remove();
  }

  /**
   * The editor configuration of a user who cannot be given the location of
   * the document does not name its parent folder, and the configuration the
   * co-editors share keeps it.
   */
  @Test
  public void testCreateEditorGivesNoParentFolderToUserWithoutDocumentLocation() throws Exception {
    // Given
    NodeImpl node = documentIn("/Users/j___/jo___/joh___/" + USER_USERNAME + "/Private/Folder", "Located Document.docx");
    Config own = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);

    // When
    Config other = editorService.createEditor("http", "127.0.0.1", 8080, "root", null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);

    // Then
    assertFalse(other.getEditorConfig().isCanAccessDocumentLocation());
    assertEquals("...", other.getDocument().getInfo().getFolder());
    assertFalse(other.getEditorPage().getDisplayPath(), other.getEditorPage().getDisplayPath().contains("Folder"));
    assertEquals("Folder", own.getDocument().getInfo().getFolder());
    assertTrue(own.getEditorPage().getDisplayPath(), own.getEditorPage().getDisplayPath().contains("Folder"));
    node.remove();
  }

  /**
   * A user the document was shared to keeps the folder of their own link to it
   * in the display path, while the folder of the document is not named.
   */
  @Test
  public void testCreateEditorKeepsOwnFolderOfSharedDocumentInDisplayPath() throws Exception {
    // Given
    NodeImpl node = documentIn("/Users/j___/jo___/joh___/" + USER_USERNAME + "/Private/Folder", "Shared Document.docx");
    NodeImpl link = documentIn("/Users/r___/ro___/root/Documents/Received", "Shared Document.docx");
    editorService.addFilePreferences(node, "root", link.getPath());
    editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);

    // When
    Config other = editorService.createEditor("http", "127.0.0.1", 8080, "root", null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);

    // Then
    assertFalse(other.getEditorConfig().isCanAccessDocumentLocation());
    assertEquals("...", other.getDocument().getInfo().getFolder());
    assertTrue(other.getEditorPage().getDisplayPath(), other.getEditorPage().getDisplayPath().contains("Received"));
    assertFalse(other.getEditorPage().getDisplayPath(), other.getEditorPage().getDisplayPath().contains("Folder"));
    // a personal drive names no space or group: the drive is kept
    assertEquals("nodeDrive", other.getEditorPage().getDrive());
    link.remove();
    node.remove();
  }

  /**
   * The editor configuration of a user who cannot browse the folder of a
   * document shared with them by name sends them back to their Shared folder;
   * without such a share, it does not.
   */
  @Test
  public void testCreateEditorSendsBackToSharedFolderOnlyUserTheDocumentIsSharedWith() throws Exception {
    // Given
    NodeImpl shared = documentIn("/Users/j___/jo___/joh___/" + USER_USERNAME + "/Private/Folder", "Shared Back Document.docx");
    shared.setPermissions(Map.of(USER_USERNAME, PermissionType.ALL, "root", PermissionType.ALL));
    shared.save();
    NodeImpl notShared = documentIn("/Users/j___/jo___/joh___/" + USER_USERNAME + "/Private/Folder", "Not Shared Document.docx");
    editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, shared.getUUID(), OnlyofficeEditorService.EDIT_MODE);
    editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, notShared.getUUID(), OnlyofficeEditorService.EDIT_MODE);

    try {
      // When
      Config sharedConfig = editorService.createEditor("http", "127.0.0.1", 8080, "root", null, shared.getUUID(), OnlyofficeEditorService.EDIT_MODE);
      Config notSharedConfig = editorService.createEditor("http", "127.0.0.1", 8080, "root", null, notShared.getUUID(), OnlyofficeEditorService.EDIT_MODE);

      // Then
      assertFalse(sharedConfig.getEditorConfig().isCanAccessDocumentLocation());
      assertTrue(sharedConfig.isSharedWithUser());
      // the editor page receives the copy made for a reader without location
      assertTrue(Config.forEditor(sharedConfig).isSharedWithUser());
      // the page reads the flag from the configuration it is given
      assertTrue(Config.forEditor(sharedConfig).toJSON().contains("\"sharedWithUser\":true"));
      assertFalse(notSharedConfig.getEditorConfig().isCanAccessDocumentLocation());
      assertFalse(notSharedConfig.isSharedWithUser());
      assertFalse(Config.forEditor(notSharedConfig).isSharedWithUser());
    } finally {
      shared.remove();
      notShared.remove();
    }
  }

  /**
   * The viewer configuration of a user who cannot browse the folder sends them
   * back to their Shared folder when the document is shared with them by name,
   * and not when they read it as a public document.
   */
  @Test
  public void testCreateViewerSendsBackToSharedFolderOnlyUserTheDocumentIsSharedWith() throws Exception {
    // Given
    NodeImpl shared = documentIn("/Users/o___/ow___/owner/Private/Folder", "Shared Viewed Document.docx");
    shared.setPermissions(Map.of(USER_USERNAME, new String[] { PermissionType.READ }));
    shared.save();
    NodeImpl publicDocument = documentIn("/Users/o___/ow___/owner/Public", "Public Viewed Document.docx");
    publicDocument.setPermissions(Map.of(IdentityConstants.ANY, new String[] { PermissionType.READ }));
    publicDocument.save();
    startSessionAs(USER_USERNAME);

    try {
      // When
      Config sharedConfig = editorService.createViewer("http", "127.0.0.1", 8080, USER_USERNAME, null, shared.getUUID());
      Config publicConfig = editorService.createViewer("http", "127.0.0.1", 8080, USER_USERNAME, null, publicDocument.getUUID());

      // Then
      assertFalse(sharedConfig.getEditorConfig().isCanAccessDocumentLocation());
      assertTrue(sharedConfig.isSharedWithUser());
      // the viewer page receives the copy made for a reader without location
      assertTrue(Config.forViewer(sharedConfig, USER_USERNAME).isSharedWithUser());
      // the page reads the flag from the configuration it is given
      assertTrue(Config.forViewer(sharedConfig, USER_USERNAME).toJSON().contains("\"sharedWithUser\":true"));
      assertFalse(publicConfig.getEditorConfig().isCanAccessDocumentLocation());
      assertFalse(publicConfig.isSharedWithUser());
      assertFalse(Config.forViewer(publicConfig, USER_USERNAME).isSharedWithUser());
    } finally {
      shared.remove();
      publicDocument.remove();
    }
  }

  /**
   * The editor configuration of a user who is not a member of the space of a
   * document names neither its folder nor its space: its drive is empty, while
   * the configuration of a member names both.
   */
  @Test
  public void testCreateEditorGivesNoSpaceToUserOutsideTheSpace() throws Exception {
    // Given
    NodeImpl node = documentIn("/Groups/spaces/team/Documents/Folder", "Team Document.docx");
    Space space = Mockito.mock(Space.class);
    SpaceService spaceService = Mockito.mock(SpaceService.class);
    Mockito.when(spaceService.getSpaceByPrettyName("team")).thenReturn(space);
    Mockito.when(spaceService.isMember(space, USER_USERNAME)).thenReturn(true);
    SpaceService initialSpaceService = onlyofficeEditorService.spaceService;
    setSpaceService(spaceService);
    try {
      Config member = editorService.createEditor("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);

      // When
      Config other = editorService.createEditor("http", "127.0.0.1", 8080, "root", null, node.getUUID(), OnlyofficeEditorService.EDIT_MODE);

      // Then
      assertEquals("", other.getEditorPage().getDrive());
      assertEquals(":.../Team Document.docx", other.getEditorPage().getDisplayPath());
      // the test container names the drive of every node "nodeDrive"
      assertEquals("nodeDrive", member.getEditorPage().getDrive());
      assertEquals("nodeDrive:Folder/Team Document.docx", member.getEditorPage().getDisplayPath());
      // the token the page holds is signed again over the document it is given: it names no folder either
      assertNotNull(other.getToken());
      assertTrue(tokenPayload(member.getToken()).contains("Folder"));
      String otherPayload = tokenPayload(other.getToken());
      assertFalse(otherPayload, otherPayload.contains("Folder"));
      assertTrue(otherPayload, otherPayload.contains("..."));
    } finally {
      setSpaceService(initialSpaceService);
      node.remove();
    }
  }

  /**
   * The display path of a document of a space names its folder and its space
   * to a member of the space, and neither to a user who is not a member.
   */
  @Test
  public void testDisplayPathOfSpaceDocumentNamesFolderOnlyToMember() throws Exception {
    // Given
    NodeImpl node = documentIn("/Groups/spaces/team/Documents/Folder", "Space Document.docx");
    Space space = Mockito.mock(Space.class);
    SpaceService spaceService = Mockito.mock(SpaceService.class);
    Mockito.when(spaceService.getSpaceByPrettyName("team")).thenReturn(space);
    Mockito.when(spaceService.isMember(space, USER_USERNAME)).thenReturn(false);
    Mockito.when(spaceService.isMember(space, "member")).thenReturn(true);
    SpaceService initialSpaceService = onlyofficeEditorService.spaceService;
    setSpaceService(spaceService);
    try {
      // When
      String forMember = onlyofficeEditorService.getDisplayPath(node, "member");
      String forOther = onlyofficeEditorService.getDisplayPath(node, USER_USERNAME);

      // Then
      // the test container names the drive of every node "nodeDrive"
      assertEquals("nodeDrive:Folder/Space Document.docx", forMember);
      assertEquals(":.../Space Document.docx", forOther);
    } finally {
      setSpaceService(initialSpaceService);
      node.remove();
    }
  }

  /**
   * A download request for an id that is not an identifier is refused.
   */
  @Test
  public void testDownloadByIdIsRefusedForMalformedId() throws Exception {
    // Given
    startSessionAs(USER_USERNAME);

    // When
    javax.ws.rs.core.Response response = new org.exoplatform.onlyoffice.rest.EditorService(editorService).download("collaboration",
                                                                                                                  "../Users/john");

    // Then
    assertEquals(400, response.getStatus());
  }

  /**
   * A user who can read a document downloads the content of one of its
   * versions by the id of the version, which is under the version storage.
   */
  @Test
  public void testDownloadByIdGivesVersionContentToReader() throws Exception {
    // Given
    NodeImpl node = documentIn("/Users/j___/jo___/joh___/" + USER_USERNAME + "/Private/Folder", "Versioned Document.docx");
    node.setPermissions(Map.of(USER_USERNAME, new String[] { PermissionType.READ }));
    node.save();
    javax.jcr.version.Version version = node.checkin();
    node.checkout();
    String frozenId = ((NodeImpl) version.getNode("jcr:frozenNode")).getIdentifier();
    String workspace = session.getWorkspace().getName();
    startSessionAs(USER_USERNAME);

    // When
    javax.ws.rs.core.Response response = new org.exoplatform.onlyoffice.rest.EditorService(editorService).download(workspace,
                                                                                                                  frozenId);

    // Then
    assertEquals(200, response.getStatus());
    assertEquals("testContent", new String(((java.io.InputStream) response.getEntity()).readAllBytes()));
    assertTrue(String.valueOf(response.getMetadata().getFirst("Content-Disposition")).contains("Versioned%20Document.docx"));
    startSessionAs("root");
    node.remove();
  }

  /**
   * The owner of a document, and a member of its space, keep the location when
   * they open one of its versions, which is under the version storage. Another
   * user does not get it.
   */
  @Test
  public void testDocumentLocationOfVersionIsTheOneOfItsDocument() throws Exception {
    // Given
    NodeImpl node = documentIn("/Users/j___/jo___/joh___/" + USER_USERNAME + "/Private/Folder", "Versioned Owner Document.docx");
    javax.jcr.version.Version version = node.checkin();
    node.checkout();
    Node frozen = version.getNode("jcr:frozenNode");

    // When
    boolean ownerCanAccess = onlyofficeEditorService.canAccessDocumentLocation(frozen, USER_USERNAME);
    boolean otherCanAccess = onlyofficeEditorService.canAccessDocumentLocation(frozen, "someone-else");

    // Then
    assertTrue(ownerCanAccess);
    assertFalse(otherCanAccess);
    node.remove();
  }

  /**
   * The name a download is given encodes the quote, the line break and the
   * asterisk of a document title, in the plain and the extended parameter.
   */
  @Test
  public void testDownloadNameEncodesQuoteLineBreakAndAsterisk() throws Exception {
    // Given
    NodeImpl node = createDocument("Named Document.docx", "nt:file", "testContent", false);
    node.addMixin("exo:rss-enable");
    node.setProperty("exo:title", "a\"b\r\nc*d.docx");
    node.setPermissions(Map.of(USER_USERNAME, new String[] { PermissionType.READ }));
    node.save();
    String workspace = session.getWorkspace().getName();
    startSessionAs(USER_USERNAME);

    // When
    javax.ws.rs.core.Response response = new org.exoplatform.onlyoffice.rest.EditorService(editorService).download(workspace,
                                                                                                                  node.getUUID());

    // Then
    assertEquals("attachment; filename=\"a%22b%0D%0Ac%2Ad.docx\"; filename*=UTF-8''a%22b%0D%0Ac%2Ad.docx",
                 response.getMetadata().getFirst("Content-Disposition"));
    startSessionAs("root");
    node.remove();
  }

  private static String tokenPayload(String token) {
    return new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]), StandardCharsets.UTF_8);
  }

  private NodeImpl documentIn(String folderPath, String title) throws Exception {
    NodeImpl node = createDocument(title, "nt:file", "testContent", false);
    Node folder = session.getRootNode();
    for (String segment : folderPath.substring(1).split("/")) {
      folder = folder.hasNode(segment) ? folder.getNode(segment) : folder.addNode(segment, "nt:folder");
    }
    session.save();
    session.move(node.getPath(), folderPath + "/" + node.getName());
    session.save();
    return (NodeImpl) session.getNodeByUUID(node.getUUID());
  }

  private void setSpaceService(SpaceService spaceService) throws Exception {
    java.lang.reflect.Field field = OnlyofficeEditorServiceImpl.class.getDeclaredField("spaceService");
    field.setAccessible(true);
    field.set(onlyofficeEditorService, spaceService);
  }

  /**
   * An anonymous visitor asks for the viewer of a document that grants no read
   * right to any user: the document is read through the request's anonymous
   * session, which refuses it.
   */
  @Test
  public void testCreateViewerRefusesAnonymousVisitorWithoutPublicRead() throws Exception {
    // Given
    NodeImpl node = createDocument("Private Document.docx", "nt:file", "testContent", false);
    node.setPermissions(Map.of(USER_USERNAME, new String[] { PermissionType.READ }));
    node.save();
    assertTrue(node.getACL().getPermissions(IdentityConstants.ANY).isEmpty());
    startAnonymousSession();

    // When / Then
    try {
      editorService.createViewer("http", "127.0.0.1", 8080, null, null, node.getUUID());
      fail("An anonymous visitor must not get the viewer of a document no user may read publicly");
    } catch (DocumentNotFoundException _) {
      // expected: the anonymous session cannot read the node, answered as a missing document
    } finally {
      node.remove();
    }
  }

  /**
   * A space manager views a member's deleted office file from the space's
   * Recycle Bin: the file only its member may read is read for them, and is
   * only read: no edition, no download, no way to its location in the trash,
   * and no way back from the viewer. The Document Server's fetch of its
   * content follows the same rule.
   */
  @Test
  public void testViewerOfADocumentInTheRecycleBinOfItsViewer() throws Exception {
    // Given
    NodeImpl node = createDocumentInTrash(TRASH_WORKSPACE, "Member Document.docx", Map.of(USER_USERNAME, PermissionType.ALL));
    RecycleBinService recycleBin = registerRecycleBin();
    try {
      startSessionAs(SPACE_MANAGER);

      // When
      Config config = editorService.createViewer("http", "127.0.0.1", 8080, SPACE_MANAGER, TRASH_WORKSPACE, node.getUUID());
      DocumentContent content = editorService.getContent(SPACE_MANAGER, config.getDocument().getKey());

      // Then
      assertEquals(OnlyofficeEditorService.VIEW_MODE, config.getEditorConfig().getMode());
      assertFalse(config.getDocument().getPermissions().isEdit());
      assertFalse(config.getDocument().getPermissions().isDownload());
      assertFalse(config.getDocument().getPermissions().isPrint());
      assertNull(config.getEditorUrl());
      assertNull(config.getDownloadUrl());
      assertFalse(config.getEditorConfig().isCanAccessDocumentLocation());
      assertTrue(config.getEditorConfig().isFromRecycleBin());
      assertTrue(config.toJSON().contains("\"fromRecycleBin\":true"));
      assertEquals("testContent", IOUtils.toString(content.getData(), "UTF-8"));
      Mockito.verify(recycleBin, Mockito.times(2)).checkCanViewDocument(node.getUUID(), SPACE_MANAGER);
    } finally {
      unregisterRecycleBin();
      removeAsSystem(node);
    }
  }

  /**
   * A document in the trash is refused to a user whose Recycle Bin it is not
   * in: neither its viewer nor, once that user lost the right to view it, the
   * Document Server's fetch of its content.
   */
  @Test
  public void testViewerOfADocumentInTheTrashIsRefusedWhenItsRecycleBinIsNotTheUsers() throws Exception {
    // Given
    NodeImpl node = createDocumentInTrash(TRASH_WORKSPACE, "Member Document.docx", Map.of(USER_USERNAME, PermissionType.ALL));
    RecycleBinService recycleBin = registerRecycleBin();
    try {
      startSessionAs(SPACE_MANAGER);
      Config config = editorService.createViewer("http", "127.0.0.1", 8080, SPACE_MANAGER, TRASH_WORKSPACE, node.getUUID());
      Mockito.doThrow(new IllegalAccessException("not a bin of the user"))
             .when(recycleBin)
             .checkCanViewDocument(node.getUUID(), SPACE_MANAGER);

      // When / Then
      assertThrows(DocumentNotFoundException.class,
                   () -> editorService.createViewer("http", "127.0.0.1", 8080, SPACE_MANAGER, TRASH_WORKSPACE, node.getUUID()));
      assertThrows(DocumentNotFoundException.class,
                   () -> editorService.getContent(SPACE_MANAGER, config.getDocument().getKey()));
    } finally {
      unregisterRecycleBin();
      removeAsSystem(node);
    }
  }

  /**
   * An anonymous visitor gets no viewer of a document in the trash, even one
   * any user may read: no Recycle Bin is asked for them.
   */
  @Test
  public void testViewerOfADocumentInTheTrashIsRefusedToAnAnonymousVisitor() throws Exception {
    // Given
    NodeImpl node = createDocumentInTrash(TRASH_WORKSPACE,
                                          "Public Document.docx",
                                          Map.of(USER_USERNAME, PermissionType.ALL, IdentityConstants.ANY, new String[] { PermissionType.READ }));
    RecycleBinService recycleBin = registerRecycleBin();
    try {
      startAnonymousSession();

      // When / Then
      assertThrows(DocumentNotFoundException.class,
                   () -> editorService.createViewer("http", "127.0.0.1", 8080, null, TRASH_WORKSPACE, node.getUUID()));
      Mockito.verify(recycleBin, Mockito.never()).checkCanViewDocument(Mockito.nullable(String.class), Mockito.nullable(String.class));
    } finally {
      unregisterRecycleBin();
      removeAsSystem(node);
    }
  }

  /**
   * The Document Server's fetch of a public document's content for an
   * anonymous visitor is refused once the document is in the trash, and asks
   * no Recycle Bin.
   */
  @Test
  public void testContentOfADocumentMovedToTheTrashIsRefusedToAnAnonymousVisitor() throws Exception {
    // Given
    NodeImpl node = createDocumentAsSystem(TRASH_WORKSPACE,
                                           "Public",
                                           "Public Document.docx",
                                           Map.of(USER_USERNAME, PermissionType.ALL, IdentityConstants.ANY, new String[] { PermissionType.READ }));
    RecycleBinService recycleBin = registerRecycleBin();
    try {
      startAnonymousSession();
      Config config = editorService.createViewer("http", "127.0.0.1", 8080, null, TRASH_WORKSPACE, node.getUUID());
      Session systemSession = node.getSession();
      Node bin = folderAsSystem(systemSession, "Trash/bin");
      systemSession.save();
      systemSession.move(node.getPath(), bin.getPath() + "/" + node.getName());
      systemSession.save();

      // When / Then
      assertThrows(DocumentNotFoundException.class, () -> editorService.getContent("null", config.getDocument().getKey()));
      Mockito.verify(recycleBin, Mockito.never()).checkCanViewDocument(Mockito.nullable(String.class), Mockito.nullable(String.class));
    } finally {
      unregisterRecycleBin();
      removeAsSystem(node);
    }
  }

  /**
   * A document its Recycle Bin let a user view, that a restore took out of the
   * trash meanwhile, is read for that user only as their own session reads it.
   */
  @Test
  public void testViewerReadsNoRestoredDocumentThroughARecycleBin() throws Exception {
    // Given
    createTrashHome();
    NodeImpl node = createDocumentAsSystem(TRASH_WORKSPACE, "Restored", "Member Document.docx", Map.of(USER_USERNAME, PermissionType.ALL));
    RecycleBinService recycleBin = registerRecycleBin();
    try {
      startSessionAs(SPACE_MANAGER);

      // When / Then
      assertThrows(DocumentNotFoundException.class,
                   () -> editorService.createViewer("http", "127.0.0.1", 8080, SPACE_MANAGER, TRASH_WORKSPACE, node.getUUID()));
      Mockito.verify(recycleBin).checkCanViewDocument(node.getUUID(), SPACE_MANAGER);
    } finally {
      unregisterRecycleBin();
      removeAsSystem(node);
    }
  }

  /**
   * A document in the trash that is no item of a Recycle Bin (a document of a
   * deleted folder) is refused to a user who may read it, and is answered as a
   * missing document to a user who may not read it, as is any document a user
   * may not read.
   */
  @Test
  public void testViewerOfADocumentInTheTrashThatIsNoItemOfARecycleBinIsRefused() throws Exception {
    // Given
    NodeImpl node = createDocumentInTrash(TRASH_WORKSPACE, "Folder Document.docx", Map.of(USER_USERNAME, PermissionType.ALL));
    RecycleBinService recycleBin = registerRecycleBin();
    Mockito.doThrow(new ObjectNotFoundException("not an item"))
           .when(recycleBin)
           .checkCanViewDocument(Mockito.eq(node.getUUID()), Mockito.anyString());
    try {
      // When / Then
      startSessionAs(USER_USERNAME);
      assertThrows(DocumentNotFoundException.class,
                   () -> editorService.createViewer("http", "127.0.0.1", 8080, USER_USERNAME, TRASH_WORKSPACE, node.getUUID()));
      startSessionAs(SPACE_MANAGER);
      assertThrows(DocumentNotFoundException.class,
                   () -> editorService.createViewer("http", "127.0.0.1", 8080, SPACE_MANAGER, TRASH_WORKSPACE, node.getUUID()));
    } finally {
      unregisterRecycleBin();
      removeAsSystem(node);
    }
  }

  /**
   * A document under a trash path of a workspace that is not the trash's is
   * never read for a user through a Recycle Bin, whose items are all in the
   * trash's workspace, where a node may share its id.
   */
  @Test
  public void testViewerReadsNoDocumentOfAnotherWorkspaceThroughARecycleBin() throws Exception {
    // Given
    createTrashHome();
    NodeImpl node = createDocumentInTrash(OTHER_WORKSPACE, "Member Document.docx", Map.of(USER_USERNAME, PermissionType.ALL));
    RecycleBinService recycleBin = registerRecycleBin();
    try {
      startSessionAs(SPACE_MANAGER);

      // When / Then
      assertThrows(DocumentNotFoundException.class,
                   () -> editorService.createViewer("http", "127.0.0.1", 8080, SPACE_MANAGER, OTHER_WORKSPACE, node.getUUID()));
      Mockito.verify(recycleBin, Mockito.never()).checkCanViewDocument(Mockito.nullable(String.class), Mockito.nullable(String.class));
    } finally {
      unregisterRecycleBin();
      removeAsSystem(node);
    }
  }

  /**
   * The viewer of a document out of the trash asks no Recycle Bin and keeps
   * its way back.
   */
  @Test
  public void testViewerOfALiveDocumentAsksNoRecycleBin() throws Exception {
    // Given
    Node node = createDocument("Live Document.docx", "nt:file", "testContent", true);
    RecycleBinService recycleBin = registerRecycleBin();
    try {
      startSessionAs(USER_USERNAME);

      // When
      Config config = editorService.createViewer("http", "127.0.0.1", 8080, USER_USERNAME, null, node.getUUID());

      // Then
      assertTrue(config.getDocument().getPermissions().isEdit());
      assertFalse(config.getEditorConfig().isFromRecycleBin());
      Mockito.verify(recycleBin, Mockito.never()).checkCanViewDocument(Mockito.nullable(String.class), Mockito.nullable(String.class));
    } finally {
      unregisterRecycleBin();
      node.remove();
    }
  }

  /**
   * A document in the trash opens in no editor, whoever may write it: it is
   * only viewed, from its Recycle Bin.
   */
  @Test
  public void testEditorOfADocumentInTheTrashIsRefused() throws Exception {
    // Given
    NodeImpl node = createDocumentInTrash(TRASH_WORKSPACE, "Member Document.docx", Map.of(USER_USERNAME, PermissionType.ALL));
    try {
      startSessionAs(USER_USERNAME);

      // When / Then
      assertThrows(DocumentNotFoundException.class,
                   () -> editorService.createEditor("http",
                                                    "127.0.0.1",
                                                    8080,
                                                    USER_USERNAME,
                                                    TRASH_WORKSPACE,
                                                    node.getUUID(),
                                                    OnlyofficeEditorService.EDIT_MODE));
    } finally {
      removeAsSystem(node);
    }
  }

  /**
   * A version of a document in the trash is viewed as that document is: read
   * only, and only for whom the document's Recycle Bin lets view it, which is
   * asked for the document and not for the version.
   */
  @Test
  public void testViewerOfAVersionOfADocumentInTheRecycleBinOfItsViewer() throws Exception {
    // Given
    NodeImpl node = createDocumentInTrash(TRASH_WORKSPACE, "Member Document.docx", Map.of(USER_USERNAME, PermissionType.ALL));
    String versionId = versionOf(node);
    RecycleBinService recycleBin = registerRecycleBin();
    try {
      startSessionAs(SPACE_MANAGER);

      // When
      Config config = editorService.createViewer("http", "127.0.0.1", 8080, SPACE_MANAGER, TRASH_WORKSPACE, versionId);
      DocumentContent content = editorService.getContent(SPACE_MANAGER, config.getDocument().getKey());

      // Then
      assertFalse(config.getDocument().getPermissions().isEdit());
      assertFalse(config.getDocument().getPermissions().isDownload());
      assertNull(config.getEditorUrl());
      assertNull(config.getDownloadUrl());
      assertTrue(config.getEditorConfig().isFromRecycleBin());
      assertEquals("testContent", IOUtils.toString(content.getData(), "UTF-8"));
      Mockito.verify(recycleBin, Mockito.times(2)).checkCanViewDocument(node.getUUID(), SPACE_MANAGER);
      Mockito.verify(recycleBin, Mockito.never()).checkCanViewDocument(versionId, SPACE_MANAGER);
    } finally {
      unregisterRecycleBin();
      removeAsSystem(node);
    }
  }

  /**
   * A version of a document in the trash is refused, viewer and content, to a
   * user whose Recycle Bin the document is not in.
   */
  @Test
  public void testViewerOfAVersionOfADocumentInTheTrashIsRefusedWhenItsRecycleBinIsNotTheUsers() throws Exception {
    // Given
    NodeImpl node = createDocumentInTrash(TRASH_WORKSPACE, "Member Document.docx", Map.of(USER_USERNAME, PermissionType.ALL));
    String versionId = versionOf(node);
    RecycleBinService recycleBin = registerRecycleBin();
    try {
      startSessionAs(SPACE_MANAGER);
      Config config = editorService.createViewer("http", "127.0.0.1", 8080, SPACE_MANAGER, TRASH_WORKSPACE, versionId);
      Mockito.doThrow(new IllegalAccessException("not a bin of the user"))
             .when(recycleBin)
             .checkCanViewDocument(node.getUUID(), SPACE_MANAGER);

      // When / Then
      assertThrows(DocumentNotFoundException.class,
                   () -> editorService.createViewer("http", "127.0.0.1", 8080, SPACE_MANAGER, TRASH_WORKSPACE, versionId));
      assertThrows(DocumentNotFoundException.class,
                   () -> editorService.getContent(SPACE_MANAGER, config.getDocument().getKey()));
    } finally {
      unregisterRecycleBin();
      removeAsSystem(node);
    }
  }

  /**
   * A version of a public document is viewed by an anonymous visitor until the
   * document is in the trash: then neither its viewer nor the Document Server's
   * fetch of its content is given, and no Recycle Bin is asked.
   */
  @Test
  public void testVersionOfADocumentMovedToTheTrashIsRefusedToAnAnonymousVisitor() throws Exception {
    // Given
    NodeImpl node = createDocumentAsSystem(TRASH_WORKSPACE,
                                           "Public",
                                           "Public Document.docx",
                                           Map.of(USER_USERNAME, PermissionType.ALL, IdentityConstants.ANY, new String[] { PermissionType.READ }));
    String versionId = versionOf(node);
    RecycleBinService recycleBin = registerRecycleBin();
    try {
      startAnonymousSession();
      Config config = editorService.createViewer("http", "127.0.0.1", 8080, null, TRASH_WORKSPACE, versionId);
      assertEquals("testContent", IOUtils.toString(editorService.getContent("null", config.getDocument().getKey()).getData(), "UTF-8"));
      Session systemSession = node.getSession();
      Node bin = folderAsSystem(systemSession, "Trash/bin");
      systemSession.save();
      systemSession.move(node.getPath(), bin.getPath() + "/" + node.getName());
      systemSession.save();

      // When / Then
      assertThrows(DocumentNotFoundException.class, () -> editorService.getContent("null", config.getDocument().getKey()));
      assertThrows(DocumentNotFoundException.class,
                   () -> editorService.createViewer("http", "127.0.0.1", 8080, null, TRASH_WORKSPACE, versionId));
      Mockito.verify(recycleBin, Mockito.never()).checkCanViewDocument(Mockito.nullable(String.class), Mockito.nullable(String.class));
    } finally {
      unregisterRecycleBin();
      removeAsSystem(node);
    }
  }

  /**
   * @return the id of a version of a document, checked in by the system, whose
   *         content ("testContent") the document no longer holds
   */
  private String versionOf(NodeImpl node) throws Exception {
    node.addMixin("mix:versionable");
    node.getSession().save();
    javax.jcr.version.Version version = node.checkin();
    node.checkout();
    node.getNode("jcr:content").setProperty("jcr:data", "liveContent");
    node.getSession().save();
    return version.getNode("jcr:frozenNode").getUUID();
  }

  /**
   * A document under the trash home of a workspace, as a deleted document is
   * in its Recycle Bin, whose own permissions are the only ones.
   */
  private NodeImpl createDocumentInTrash(String workspace, String title, Map<String, String[]> permissions) throws Exception {
    return createDocumentAsSystem(workspace, "Trash/bin", title, permissions);
  }

  /**
   * A document created in a system session under a folder of a workspace,
   * whose own permissions are the only ones.
   */
  private NodeImpl createDocumentAsSystem(String workspace,
                                          String folderPath,
                                          String title,
                                          Map<String, String[]> permissions) throws Exception {
    Session systemSession = SessionProviderService.getSystemSessionProvider()
                                                  .getSession(workspace, SessionProviderService.getRepository());
    NodeImpl node = (NodeImpl) folderAsSystem(systemSession, folderPath).addNode(title, "nt:file");
    node.addMixin("exo:privilegeable");
    Node contentNode = node.addNode("jcr:content", "nt:unstructured");
    contentNode.setProperty("jcr:mimeType", "application/vnd.oasis.opendocument.text");
    contentNode.setProperty("jcr:lastModified", Calendar.getInstance());
    contentNode.setProperty("jcr:data", "testContent");
    node.addMixin("mix:referenceable");
    systemSession.save();
    node.setPermissions(permissions);
    node.save();
    return node;
  }

  /**
   * The trash home of the trash's workspace, which the test repository holds
   * only once a test creates it: without it no Recycle Bin is asked.
   */
  private void createTrashHome() throws Exception {
    Session systemSession = SessionProviderService.getSystemSessionProvider()
                                                  .getSession(TRASH_WORKSPACE, SessionProviderService.getRepository());
    folderAsSystem(systemSession, "Trash");
    systemSession.save();
  }

  private Node folderAsSystem(Session systemSession, String folderPath) throws Exception {
    Node folder = systemSession.getRootNode();
    for (String segment : folderPath.split("/")) {
      folder = folder.hasNode(segment) ? folder.getNode(segment) : folder.addNode(segment, "nt:folder");
    }
    return folder;
  }

  private void removeAsSystem(NodeImpl node) throws Exception {
    Session systemSession = SessionProviderService.getSystemSessionProvider()
                                                  .getSession(node.getSession().getWorkspace().getName(),
                                                              SessionProviderService.getRepository());
    systemSession.getNodeByUUID(node.getUUID()).remove();
    systemSession.save();
  }

  private RecycleBinService registerRecycleBin() {
    RecycleBinService recycleBin = Mockito.mock(RecycleBinService.class);
    getContainer().registerComponentInstance(RecycleBinService.class, recycleBin);
    return recycleBin;
  }

  private void unregisterRecycleBin() {
    getContainer().unregisterComponent(RecycleBinService.class);
  }

  /**
   * The editor page opens an anonymous visitor in view mode whatever mode the
   * link asks for, and a user in the mode the link asks for.
   */
  @Test
  public void testResolveMode() {
    assertEquals(OnlyofficeEditorService.VIEW_MODE, OnlyofficeEditorService.resolveMode(null, null));
    assertEquals(OnlyofficeEditorService.VIEW_MODE,
                 OnlyofficeEditorService.resolveMode(null, OnlyofficeEditorService.EDIT_MODE));
    assertEquals(OnlyofficeEditorService.EDIT_MODE,
                 OnlyofficeEditorService.resolveMode(USER_USERNAME, OnlyofficeEditorService.EDIT_MODE));
    assertNull(OnlyofficeEditorService.resolveMode(USER_USERNAME, null));
  }

  /**
   * Creates, as the given user, the config a document conversion (a thumbnail)
   * creates before requesting the Document Server, and returns its key.
   */
  private String createConversionConfig(Node node, String userId) throws Exception {
    String baseUrl = System.getProperty("exo.base.url");
    System.setProperty("exo.base.url", "http://127.0.0.1:8080");
    try {
      Config config = onlyofficeEditorService.createConfigForConversion(userId, node);
      assertEquals("", config.getExplorerUrl());
      return config.getDocument().getKey();
    } finally {
      if (baseUrl == null) {
        System.clearProperty("exo.base.url");
      } else {
        System.setProperty("exo.base.url", baseUrl);
      }
    }
  }

  /**
   * Stores, as the given user, a conversion config that is still active and
   * was never opened by an editor, and returns its key.
   */
  private String storeUnopenedConversionConfig(Node node, String userId) throws Exception {
    String key = createConversionConfig(node, userId);
    Config config = rdbmsStorage().getConfigsByKey(key).get(userId);
    config.setClosedTime(null);
    onlyofficeEditorService.cachedEditorConfigStorage.saveConfig(List.of(key, node.getUUID()), config, false);
    return key;
  }

  private RDBMSEditorConfigStorageImpl rdbmsStorage() {
    return getContainer().getComponentInstanceOfType(RDBMSEditorConfigStorageImpl.class);
  }

}
