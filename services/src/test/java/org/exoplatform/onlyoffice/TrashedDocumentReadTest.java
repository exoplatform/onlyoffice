/**
 * This file is part of the Meeds project (https://meeds.io/).
 *
 * Copyright (C) 2026 Meeds Association contact@meeds.io
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 3 of the License, or (at your option) any later version.
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin Street, Fifth Floor, Boston, MA 02110-1301, USA.
 */
package org.exoplatform.onlyoffice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.lang.reflect.Field;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicReference;

import javax.jcr.AccessDeniedException;
import javax.jcr.ItemNotFoundException;
import javax.jcr.Node;
import javax.jcr.PathNotFoundException;
import javax.jcr.Property;
import javax.jcr.RepositoryException;
import javax.jcr.Session;
import javax.jcr.nodetype.NodeType;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedConstruction;

import org.exoplatform.onlyoffice.jcr.CMSNodeFinder;
import org.exoplatform.onlyoffice.jpa.storage.cache.CachedEditorConfigStorage;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.cms.link.LinkManager;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.ext.app.SessionProviderService;
import org.exoplatform.services.jcr.ext.hierarchy.NodeHierarchyCreator;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.MembershipEntry;

/**
 * A document in the trash is read by the platform administrators only, until it
 * is restored (EXO-93306): by its identifier, by its path, by the key of an
 * editor session and as the document of a version, and a save keeps its own
 * answer.
 */
public class TrashedDocumentReadTest {

  private static final String                    WORKSPACE = "collaboration";

  private static final String                    DOC_ID    = "docId";

  private static final String                    USER      = "john";

  private static final String                    TRASHED_PATH = "/Users/john/Private/trashed.docx";

  private static final String                    MISSING_PATH = "/Users/john/Private/missing.docx";

  private static final Identity                  MEMBER    = new Identity(USER);

  private static final Identity                  ADMINISTRATOR =
                                                               new Identity(USER,
                                                                            Set.of(new MembershipEntry("/platform/administrators",
                                                                                                       "member")));

  private final AtomicReference<SessionProvider> slot      = new AtomicReference<>();

  private TrashService                           trashService;

  private OnlyofficeEditorServiceImpl            service;

  private Node                                   node;

  private MockedConstruction<SessionProvider>    created;

  @Before
  public void setUp() throws Exception {
    SessionProvider callerProvider = mock(SessionProvider.class);
    slot.set(callerProvider);
    SessionProviderService providers = mock(SessionProviderService.class);
    when(providers.getSessionProvider(isNull())).thenAnswer(i -> slot.get());
    doAnswer(i -> {
      slot.set(i.getArgument(1));
      return null;
    }).when(providers).setSessionProvider(isNull(), any());

    trashService = mock(TrashService.class);
    node = mock(Node.class);
    service = mock(OnlyofficeEditorServiceImpl.class, CALLS_REAL_METHODS);
    set("trashService", trashService);
    set("sessionProviders", providers);
    set("docBuilderAssets", new ConcurrentHashMap<>());
    set("listeners", new ConcurrentLinkedQueue<>());
    doReturn(node).when(service).nodeByUUID(WORKSPACE, DOC_ID);
    created = mockConstruction(SessionProvider.class);
    ConversationState.setCurrent(new ConversationState(MEMBER));
  }

  @After
  public void tearDown() {
    created.close();
    ConversationState.setCurrent(null);
  }

  @Test
  public void aDocumentOutsideTheTrashIsReadByAnyUser() throws Exception {
    assertSame(node, service.getDocumentById(WORKSPACE, DOC_ID));
  }

  @Test
  public void aDocumentInTheTrashIsAnsweredAsMissingToAUserWhoIsNotAnAdministrator() throws Exception {
    when(trashService.isInTrash(node)).thenReturn(true);
    doThrow(new ItemNotFoundException("gone")).when(service).nodeByUUID(WORKSPACE, "missing");

    DocumentNotFoundException trashed = assertThrows(DocumentNotFoundException.class,
                                                     () -> service.getDocumentById(WORKSPACE, DOC_ID));
    DocumentNotFoundException missing = assertThrows(DocumentNotFoundException.class,
                                                     () -> service.getDocumentById(WORKSPACE, "missing"));

    assertEquals(missing.getMessage().replace("missing", "<id>"), trashed.getMessage().replace(DOC_ID, "<id>"));
  }

  @Test
  public void aDocumentInTheTrashIsAnsweredWithTheDefaultWorkspaceOfAMissingOne() throws Exception {
    RepositoryService jcrService = mock(RepositoryService.class, RETURNS_DEEP_STUBS);
    when(jcrService.getCurrentRepository().getConfiguration().getDefaultWorkspaceName()).thenReturn(WORKSPACE);
    set("jcrService", jcrService);
    when(trashService.isInTrash(node)).thenReturn(true);

    DocumentNotFoundException trashed = assertThrows(DocumentNotFoundException.class,
                                                     () -> service.getDocumentById(null, DOC_ID));

    assertTrue(trashed.getMessage(), trashed.getMessage().endsWith("workspace: " + WORKSPACE));
  }

  @Test
  public void aPlatformAdministratorReadsADocumentInTheTrash() throws Exception {
    when(trashService.isInTrash(node)).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(ADMINISTRATOR));

    assertSame(node, service.getDocumentById(WORKSPACE, DOC_ID));
  }

  @Test
  public void aMissingIdentityIsNotAnAdministrator() throws Exception {
    when(trashService.isInTrash(node)).thenReturn(true);
    ConversationState.setCurrent(null);

    assertThrows(DocumentNotFoundException.class, () -> service.getDocumentById(WORKSPACE, DOC_ID));
  }

  @Test
  public void aDocumentThatCannotBeTestedForTheTrashIsAnsweredAsAMissingOne() throws Exception {
    when(trashService.isInTrash(node)).thenThrow(new RepositoryException("down"));
    doThrow(new ItemNotFoundException("gone")).when(service).nodeByUUID(WORKSPACE, "missing");

    DocumentNotFoundException untested = assertThrows(DocumentNotFoundException.class,
                                                      () -> service.getDocumentById(WORKSPACE, DOC_ID));
    DocumentNotFoundException missing = assertThrows(DocumentNotFoundException.class,
                                                     () -> service.getDocumentById(WORKSPACE, "missing"));

    assertEquals(missing.getMessage().replace("missing", "<id>"), untested.getMessage().replace(DOC_ID, "<id>"));
  }

  @Test
  public void theContentOfAnEditorSessionOnADocumentInTheTrashIsAnsweredAsOnAMissingNodeToAUserWhoIsNotAnAdministrator()
                                                                                                                       throws Exception {
    when(trashService.isInTrash(node)).thenReturn(true);
    sessionOfTheUser(MEMBER);

    assertAnsweredAsAMissingNode(contentFailure());
  }

  @Test
  public void theContentOfAnEditorSessionOnADocumentThatCannotBeTestedForTheTrashIsAnsweredAsOnAMissingNode() throws Exception {
    when(trashService.isInTrash(node)).thenThrow(new RepositoryException("down"));
    sessionOfTheUser(MEMBER);

    assertAnsweredAsAMissingNode(contentFailure());
  }

  @Test
  public void theContentOfAnEditorSessionOnADocumentInTheTrashIsGivenToAPlatformAdministrator() throws Exception {
    when(trashService.isInTrash(node)).thenReturn(true);
    sessionOfTheUser(ADMINISTRATOR);

    assertNotNull(service.getContent(USER, "key"));
  }

  @Test
  public void theVersionOfADocumentInTheTrashIsNotGivenToAUserWhoIsNotAnAdministrator() throws Exception {
    Node live = liveDocumentOfAVersion();
    when(trashService.isInTrash(live)).thenReturn(true);

    assertThrows(DocumentNotFoundException.class, () -> service.getDocumentContent(WORKSPACE, "version"));
  }

  @Test
  public void theVersionOfADocumentInTheTrashIsGivenToAPlatformAdministrator() throws Exception {
    Node live = liveDocumentOfAVersion();
    when(trashService.isInTrash(live)).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(ADMINISTRATOR));

    DocumentContent content = service.getDocumentContent(WORKSPACE, "version");

    assertEquals("report.docx", content.getName());
  }

  @Test
  public void theVersionOfADocumentOutsideTheTrashIsGivenToAnyUser() throws Exception {
    liveDocumentOfAVersion();

    assertEquals("report.docx", service.getDocumentContent(WORKSPACE, "version").getName());
  }

  /**
   * A version is read as the document it versions is.
   */
  @Test
  public void aVersionOfADocumentInTheTrashAskedForByItsIdIsAnsweredAsMissingToAUserWhoIsNotAnAdministrator() throws Exception {
    Node live = liveDocumentOfAVersion();
    when(trashService.isInTrash(live)).thenReturn(true);

    assertThrows(DocumentNotFoundException.class, () -> service.getDocumentById(WORKSPACE, "version"));
  }

  @Test
  public void aVersionOfADocumentInTheTrashAskedForByItsIdIsGivenToAPlatformAdministrator() throws Exception {
    Node live = liveDocumentOfAVersion();
    when(trashService.isInTrash(live)).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(ADMINISTRATOR));

    assertNotNull(service.getDocumentById(WORKSPACE, "version"));
  }

  @Test
  public void aVersionOfADocumentOutsideTheTrashAskedForByItsIdIsGivenToAnyUser() throws Exception {
    liveDocumentOfAVersion();

    assertNotNull(service.getDocumentById(WORKSPACE, "version"));
  }

  /**
   * The save of an editor session answers a document in the trash as one in the
   * trash.
   */
  @Test
  public void theSaveOfADocumentInTheTrashIsAnsweredAsOneInTheTrash() throws Exception {
    when(trashService.isInTrash(node)).thenReturn(true);
    doReturn(node).when(service).findDocumentById(WORKSPACE, DOC_ID);
    Config config = mock(Config.class);
    Config.Document document = mock(Config.Document.class);
    when(document.getKey()).thenReturn("key");
    when(config.getWorkspace()).thenReturn(WORKSPACE);
    when(config.getDocId()).thenReturn(DOC_ID);
    when(config.getDocument()).thenReturn(document);
    DocumentStatus status = mock(DocumentStatus.class);
    when(status.getConfig()).thenReturn(config);
    when(status.getUserId()).thenReturn(USER);
    doNothing().when(service).validateUser(eq(USER), any());
    doReturn(false).when(service).isSupersededKey(config);
    doReturn(MEMBER).when(service).userIdentity(USER);

    DocumentNotFoundException refused = assertThrows(DocumentNotFoundException.class, () -> service.download(status));

    assertTrue(refused.getMessage(), refused.getMessage().startsWith("The document is in trash."));
  }

  @Test
  public void aVersionAskedForByItsIdWhoseDocumentCannotBeFoundIsAnsweredAsMissingToAUserWhoIsNotAnAdministrator() throws Exception {
    liveDocumentOfAVersion();
    when(sessionOfTheVersion().getNodeByUUID("live")).thenThrow(new ItemNotFoundException("gone"));

    assertThrows(DocumentNotFoundException.class, () -> service.getDocumentById(WORKSPACE, "version"));
  }

  @Test
  public void aVersionAskedForByItsIdWhoseDocumentCannotBeReadIsAnsweredAsMissingToAUserWhoIsNotAnAdministrator() throws Exception {
    liveDocumentOfAVersion();
    when(sessionOfTheVersion().getNodeByUUID("live")).thenThrow(new AccessDeniedException("denied"));

    assertThrows(DocumentNotFoundException.class, () -> service.getDocumentById(WORKSPACE, "version"));
  }

  @Test
  public void aVersionAskedForByItsIdWhoseDocumentCannotBeFoundIsGivenToAPlatformAdministrator() throws Exception {
    liveDocumentOfAVersion();
    when(sessionOfTheVersion().getNodeByUUID("live")).thenThrow(new ItemNotFoundException("gone"));
    ConversationState.setCurrent(new ConversationState(ADMINISTRATOR));

    assertNotNull(service.getDocumentById(WORKSPACE, "version"));
  }

  @Test
  public void aPathInTheTrashIsAnsweredAsAMissingPathToAUserWhoIsNotAnAdministrator() throws Exception {
    Node trashed = nodeAtPath(TRASHED_PATH);
    when(trashService.isInTrash(trashed)).thenReturn(true);

    PathNotFoundException missing = assertThrows(PathNotFoundException.class, () -> editorOf(MISSING_PATH));
    PathNotFoundException ofEditor = assertThrows(PathNotFoundException.class, () -> editorOf(TRASHED_PATH));
    PathNotFoundException ofViewer = assertThrows(PathNotFoundException.class, () -> viewerOf(TRASHED_PATH));

    assertEquals(missing.getMessage().replace(MISSING_PATH, "<path>"), ofEditor.getMessage().replace(TRASHED_PATH, "<path>"));
    assertEquals(missing.getMessage().replace(MISSING_PATH, "<path>"), ofViewer.getMessage().replace(TRASHED_PATH, "<path>"));
    assertFalse(ofEditor.getMessage(), ofEditor.getMessage().contains(DOC_ID));
    assertFalse(ofViewer.getMessage(), ofViewer.getMessage().contains(DOC_ID));
  }

  @Test
  public void aPathInTheTrashIsNotWrittenForAUserWhoIsNotAnAdministrator() throws Exception {
    Node trashed = nodeAtPath(TRASHED_PATH);
    when(trashService.isInTrash(trashed)).thenReturn(true);

    assertThrows(PathNotFoundException.class, () -> editorOf(TRASHED_PATH));
    assertThrows(PathNotFoundException.class, () -> viewerOf(TRASHED_PATH));

    verify(trashed, never()).addMixin(anyString());
    verify(trashed, never()).save();
  }

  @Test
  public void aPathInTheTrashIsInitialisedForAPlatformAdministrator() throws Exception {
    Node trashed = nodeAtPath(TRASHED_PATH);
    when(trashService.isInTrash(trashed)).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(ADMINISTRATOR));

    assertEquals(DOC_ID, initialised(TRASHED_PATH));
    verify(trashed).addMixin("mix:referenceable");
  }

  @Test
  public void aPathOutsideTheTrashIsInitialisedForAnyUser() throws Exception {
    Node file = nodeAtPath(TRASHED_PATH);

    assertEquals(DOC_ID, initialised(TRASHED_PATH));
    verify(file).addMixin("mix:referenceable");
  }

  /** The id a path is initialised with; a path answered as a missing one is a failed assertion. */
  private String initialised(String path) throws Exception {
    try {
      return service.initDocument(WORKSPACE, path);
    } catch (PathNotFoundException e) {
      throw new AssertionError("answered as a missing path: " + e.getMessage(), e);
    }
  }

  private Config editorOf(String path) throws Exception {
    return service.createEditor("http", "localhost", 8080, USER, WORKSPACE, path, "edit");
  }

  private Config viewerOf(String path) throws Exception {
    return service.createViewer("http", "localhost", 8080, USER, WORKSPACE, path);
  }

  /**
   * A document found by its path, which the platform's own finder resolves; any
   * other path is one the finder does not find.
   */
  private Node nodeAtPath(String path) throws Exception {
    Session session = mock(Session.class);
    when(session.itemExists(path)).thenReturn(true);
    Node file = mock(Node.class);
    when(file.isNode()).thenReturn(true);
    when(file.getUUID()).thenReturn(DOC_ID);
    NodeType type = mock(NodeType.class);
    when(type.getName()).thenReturn("nt:file");
    when(file.getPrimaryNodeType()).thenReturn(type);
    when(file.canAddMixin("mix:referenceable")).thenReturn(true);
    when(session.getItem(path)).thenReturn(file);
    doReturn(true).when(service).canEditDocument(file);
    when(slot.get().getSession(eq(WORKSPACE), any())).thenReturn(session);
    set("jcrService", mock(RepositoryService.class));
    set("finder", new CMSNodeFinder(mock(RepositoryService.class),
                                    mock(LinkManager.class),
                                    mock(SessionProviderService.class),
                                    mock(NodeHierarchyCreator.class)));
    return file;
  }

  /** The failure of the content fetch of the editor session, which a node that does not exist makes with the same type. */
  private RepositoryException contentFailure() throws Exception {
    return assertThrows(RepositoryException.class, () -> service.getContent(USER, "key"));
  }

  /**
   * The failure is the one a node that does not exist makes in the same fetch,
   * the lookup of the node failing, and it names neither the document nor the
   * workspace.
   */
  private void assertAnsweredAsAMissingNode(RepositoryException failure) throws Exception {
    doThrow(new ItemNotFoundException("gone")).when(service).nodeByUUID(WORKSPACE, DOC_ID);
    RepositoryException missing = contentFailure();

    assertEquals(missing.getClass(), failure.getClass());
    assertFalse(failure.getMessage(), String.valueOf(failure.getMessage()).contains(DOC_ID));
    assertFalse(failure.getMessage(), String.valueOf(failure.getMessage()).contains(WORKSPACE));
  }

  private void sessionOfTheUser(Identity identity) throws Exception {
    CachedEditorConfigStorage storage = mock(CachedEditorConfigStorage.class);
    Config config = mock(Config.class);
    Config.Document document = mock(Config.Document.class);
    // the content is served only for the document key of a configuration
    when(document.getKey()).thenReturn("key");
    when(config.getWorkspace()).thenReturn(WORKSPACE);
    when(config.getDocId()).thenReturn(DOC_ID);
    when(config.getDocument()).thenReturn(document);
    ConcurrentHashMap<String, Config> byUser = new ConcurrentHashMap<>();
    byUser.put(USER, config);
    when(storage.getConfigsByKey("key")).thenReturn(byUser);
    set("cachedEditorConfigStorage", storage);
    doNothing().when(service).validateUser(eq(USER), any());
    doReturn(identity).when(service).userIdentity(USER);
    // what the fetch serves when the document is not hidden
    doReturn(content("abc")).when(service).nodeContent(node);
  }

  private static Node content(String data) throws Exception {
    Node content = mock(Node.class);
    Property mimeType = mock(Property.class);
    when(mimeType.getString()).thenReturn("text/plain");
    Property stream = mock(Property.class);
    when(stream.getStream()).thenReturn(new ByteArrayInputStream(data.getBytes()));
    when(content.getProperty("jcr:mimeType")).thenReturn(mimeType);
    when(content.getProperty("jcr:data")).thenReturn(stream);
    when(content.hasProperty("jcr:mimeType")).thenReturn(true);
    return content;
  }

  /** The session of the version the fixture of {@link #liveDocumentOfAVersion()} finds by its id. */
  private Session sessionOfTheVersion() throws Exception {
    return service.nodeByUUID(WORKSPACE, "version").getSession();
  }

  /** A version, found by its id, of a live document that is read with the session of the caller. */
  private Node liveDocumentOfAVersion() throws Exception {
    Node version = mock(Node.class);
    Node live = mock(Node.class);
    Session session = mock(Session.class);
    Property primaryType = mock(Property.class);
    when(primaryType.getString()).thenReturn("nt:file");
    Property frozenUuid = mock(Property.class);
    when(frozenUuid.getString()).thenReturn("live");
    when(version.isNodeType("nt:frozenNode")).thenReturn(true);
    when(version.hasProperty("jcr:frozenPrimaryType")).thenReturn(true);
    when(version.getProperty("jcr:frozenPrimaryType")).thenReturn(primaryType);
    when(version.getProperty("jcr:frozenUuid")).thenReturn(frozenUuid);
    when(version.getSession()).thenReturn(session);
    when(session.getNodeByUUID("live")).thenReturn(live);
    when(live.getName()).thenReturn("report.docx");
    Node versionContent = content("abc");
    when(version.getNode("jcr:content")).thenReturn(versionContent);
    doReturn(version).when(service).nodeByUUID(WORKSPACE, "version");
    doReturn(false).when(service).isSuspendDownloadDocument();
    return live;
  }

  private void set(String name, Object value) throws Exception {
    Field field = OnlyofficeEditorServiceImpl.class.getDeclaredField(name);
    field.setAccessible(true);
    field.set(service, value);
  }
}
