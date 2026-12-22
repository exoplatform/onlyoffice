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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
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
import java.net.URI;
import java.util.ListResourceBundle;
import java.util.Locale;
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

import org.exoplatform.onlyoffice.cometd.CometdOnlyofficeService;
import org.exoplatform.onlyoffice.documents.OnlyofficeDocumentEditorPlugin;
import org.exoplatform.onlyoffice.jcr.CMSNodeFinder;
import org.exoplatform.onlyoffice.jpa.storage.cache.CachedEditorConfigStorage;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.cms.link.LinkManager;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.ext.app.SessionProviderService;
import org.exoplatform.services.jcr.ext.hierarchy.NodeHierarchyCreator;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.resources.ResourceBundleService;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.MembershipEntry;

/**
 * A document in the trash is read by the platform administrators only, until it
 * is restored (EXO-93306): by its identifier, by its path and as the document
 * of a version, and a save keeps its own answer. By the key of an editor
 * session, it is read only as its Recycle Bin lets the user view it,
 * administrators included.
 */
public class TrashedDocumentReadTest {

  private static final String                    WORKSPACE = "collaboration";

  private static final String                    DOC_ID    = "docId";

  private static final String                    USER      = "john";

  private static final String                    TRASHED_PATH = "/Users/john/Private/trashed.docx";

  private static final String                    MISSING_PATH = "/Users/john/Private/missing.docx";

  private static final String                    SHORTCUT_PATH = "/Users/john/Private/shortcut.docx";

  private static final String                    SHORTCUT_ID = "shortcutId";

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

  private LinkManager                            linkManager;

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
    // no document of these tests lies in a space keeping its documents inside
    doReturn(mock(DocumentSpaceGuard.class)).when(service).getDocumentSpaceGuard();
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

    assertAnsweredAsAMissingNode(contentNotFound());
  }

  @Test
  public void theContentOfAnEditorSessionOnADocumentThatCannotBeTestedForTheTrashIsNotServed() throws Exception {
    when(trashService.isInTrash(node)).thenThrow(new RepositoryException("down"));
    sessionOfTheUser(MEMBER);

    RepositoryException failure = contentFailure();

    assertFalse(failure.getMessage(), String.valueOf(failure.getMessage()).contains(DOC_ID));
    assertFalse(failure.getMessage(), String.valueOf(failure.getMessage()).contains(WORKSPACE));
  }

  @Test
  public void theContentOfAnEditorSessionOnADocumentInTheTrashIsAnsweredAsOnAMissingNodeToAPlatformAdministratorNoRecycleBinLetsViewIt()
                                                                                                                                   throws Exception {
    when(trashService.isInTrash(node)).thenReturn(true);
    sessionOfTheUser(ADMINISTRATOR);

    assertAnsweredAsAMissingNode(contentNotFound());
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
   * The content of an editor session on a version is read as the document the
   * version versions is: by the Recycle Bin rule, administrators included.
   */
  @Test
  public void theContentOfAnEditorSessionOnAVersionOfADocumentInTheTrashIsAnsweredAsMissingToAUserWhoIsNotAnAdministrator()
                                                                                                                         throws Exception {
    Node live = liveDocumentOfAVersion();
    when(trashService.isInTrash(live)).thenReturn(true);
    sessionOfTheUser(MEMBER, "version");

    assertThrows(DocumentNotFoundException.class, () -> service.getContent(USER, "key"));
  }

  @Test
  public void theContentOfAnEditorSessionOnAVersionOfADocumentInTheTrashIsAnsweredAsMissingToAPlatformAdministratorNoRecycleBinLetsViewIt()
                                                                                                                                       throws Exception {
    Node live = liveDocumentOfAVersion();
    when(trashService.isInTrash(live)).thenReturn(true);
    sessionOfTheUser(ADMINISTRATOR, "version");

    assertThrows(DocumentNotFoundException.class, () -> service.getContent(USER, "key"));
  }

  @Test
  public void theContentOfAnEditorSessionOnAVersionWhoseDocumentCannotBeFoundIsAnsweredAsMissing() throws Exception {
    liveDocumentOfAVersion();
    when(sessionOfTheVersion().getNodeByUUID("live")).thenThrow(new ItemNotFoundException("gone"));
    sessionOfTheUser(MEMBER, "version");

    assertThrows(DocumentNotFoundException.class, () -> service.getContent(USER, "key"));
  }

  @Test
  public void theContentOfAnEditorSessionOnAVersionOfADocumentOutsideTheTrashIsServed() throws Exception {
    liveDocumentOfAVersion();
    sessionOfTheUser(MEMBER, "version");

    assertEquals("abc", new String(service.getContent(USER, "key").getData().readAllBytes()));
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

  /**
   * The finder follows a shortcut to its document, so the document a shortcut
   * left outside the trash leads to is tested as a document found by its path is.
   */
  @Test
  public void aShortcutToADocumentInTheTrashIsAnsweredAsNothingFoundToAUserWhoIsNotAnAdministrator() throws Exception {
    Node trashed = mock(Node.class);
    shortcutTo(trashed);
    when(trashService.isInTrash(trashed)).thenReturn(true);

    assertNull(service.getDocument(WORKSPACE, SHORTCUT_PATH));
  }

  @Test
  public void aShortcutToADocumentInTheTrashIsAnsweredAsAShortcutToADocumentThatDoesNotExist() throws Exception {
    Node trashed = mock(Node.class);
    shortcutTo(trashed);
    when(trashService.isInTrash(trashed)).thenReturn(true);
    Object ofTheTrash = service.getDocument(WORKSPACE, SHORTCUT_PATH);
    when(linkManager.getTarget(any(Node.class))).thenThrow(new ItemNotFoundException("gone"));
    Object ofAMissingDocument = service.getDocument(WORKSPACE, SHORTCUT_PATH);

    assertNull(ofAMissingDocument);
    assertEquals(ofAMissingDocument, ofTheTrash);
  }

  @Test
  public void aShortcutToADocumentThatCannotBeTestedForTheTrashIsAnsweredAsNothingFound() throws Exception {
    Node untested = mock(Node.class);
    shortcutTo(untested);
    when(trashService.isInTrash(untested)).thenThrow(new RepositoryException("down"));

    assertNull(service.getDocument(WORKSPACE, SHORTCUT_PATH));
  }

  @Test
  public void aShortcutToADocumentInTheTrashIsFollowedForAPlatformAdministrator() throws Exception {
    Node trashed = mock(Node.class);
    shortcutTo(trashed);
    when(trashService.isInTrash(trashed)).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(ADMINISTRATOR));

    assertSame(trashed, service.getDocument(WORKSPACE, SHORTCUT_PATH));
  }

  @Test
  public void aShortcutToADocumentOutsideTheTrashIsFollowedForAnyUser() throws Exception {
    Node document = mock(Node.class);
    shortcutTo(document);

    assertSame(document, service.getDocument(WORKSPACE, SHORTCUT_PATH));
  }

  @Test
  public void aPathInTheTrashIsAnsweredAsNothingFoundToAUserWhoIsNotAnAdministrator() throws Exception {
    Node trashed = nodeAtPath(TRASHED_PATH);
    when(trashService.isInTrash(trashed)).thenReturn(true);

    assertNull(service.getDocument(WORKSPACE, TRASHED_PATH));
  }

  @Test
  public void aPathInTheTrashIsFoundByAPlatformAdministrator() throws Exception {
    Node trashed = nodeAtPath(TRASHED_PATH);
    when(trashService.isInTrash(trashed)).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(ADMINISTRATOR));

    assertSame(trashed, service.getDocument(WORKSPACE, TRASHED_PATH));
  }

  @Test
  public void aPathOutsideTheTrashIsFoundByAnyUser() throws Exception {
    Node file = nodeAtPath(TRASHED_PATH);

    assertSame(file, service.getDocument(WORKSPACE, TRASHED_PATH));
  }

  /**
   * The preview of a document, asked for by the id of a shortcut that outlives
   * its document sent to the trash, initialises nothing and gives no settings.
   */
  @Test
  public void thePreviewThroughAShortcutToADocumentInTheTrashGivesNothingAndWritesNothingToAUserWhoIsNotAnAdministrator()
                                                                                                                      throws Exception {
    Node trashed = documentOfAShortcutInTheTrash();
    OnlyofficeDocumentEditorPlugin plugin = plugin();

    assertNull(plugin.initPreview(SHORTCUT_ID, WORKSPACE, URI.create("http://localhost:8080/portal"), Locale.ENGLISH));

    verify(trashed, never()).addMixin(anyString());
    verify(trashed, never()).save();
  }

  @Test
  public void thePreviewThroughAShortcutToADocumentInTheTrashIsGivenToAPlatformAdministrator() throws Exception {
    documentOfAShortcutInTheTrash();
    ConversationState.setCurrent(new ConversationState(ADMINISTRATOR));

    assertNotNull(plugin().initPreview(SHORTCUT_ID, WORKSPACE, URI.create("http://localhost:8080/portal"), Locale.ENGLISH));
  }

  @Test
  public void theActivityOfAShortcutToADocumentInTheTrashWritesNothingForAUserWhoIsNotAnAdministrator() throws Exception {
    Node trashed = documentOfAShortcutInTheTrash();
    OnlyofficeDocumentEditorPlugin plugin = plugin();

    try {
      plugin.initActivity(SHORTCUT_ID, WORKSPACE, "activityId");
    } finally {
      // a document that is initialised goes on to need a portal request: the write is what is checked
      verify(trashed, never()).addMixin(anyString());
      verify(trashed, never()).save();
    }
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

  /**
   * A shortcut found by its path, which the platform's own finder follows to
   * the given document.
   */
  private Node shortcutTo(Node document) throws Exception {
    Session session = mock(Session.class, RETURNS_DEEP_STUBS);
    Node shortcut = mock(Node.class);
    linkManager = mock(LinkManager.class);
    when(session.getWorkspace().getName()).thenReturn(WORKSPACE);
    when(session.itemExists(SHORTCUT_PATH)).thenReturn(true);
    when(session.getItem(SHORTCUT_PATH)).thenReturn(shortcut);
    when(shortcut.getPath()).thenReturn(SHORTCUT_PATH);
    when(shortcut.getSession()).thenReturn(session);
    when(shortcut.isNodeType("exo:symlink")).thenReturn(true);
    when(linkManager.isLink(shortcut)).thenReturn(true);
    when(linkManager.getTarget(shortcut)).thenReturn(document);
    when(document.isNode()).thenReturn(true);
    when(slot.get().getSession(eq(WORKSPACE), any())).thenReturn(session);
    set("jcrService", mock(RepositoryService.class));
    set("finder", new CMSNodeFinder(mock(RepositoryService.class),
                                    linkManager,
                                    mock(SessionProviderService.class),
                                    mock(NodeHierarchyCreator.class)));
    doReturn(shortcut).when(service).nodeByUUID(WORKSPACE, SHORTCUT_ID);
    return shortcut;
  }

  /**
   * The document of a shortcut that is not in the trash, which is: the document
   * can be edited and previewed, and is the one that holds the writes.
   */
  private Node documentOfAShortcutInTheTrash() throws Exception {
    Node trashed = mock(Node.class);
    NodeType type = mock(NodeType.class);
    when(type.getName()).thenReturn("nt:file");
    when(trashed.getPrimaryNodeType()).thenReturn(type);
    when(trashed.canAddMixin("mix:referenceable")).thenReturn(true);
    when(trashed.getUUID()).thenReturn(DOC_ID);
    shortcutTo(trashed);
    when(trashService.isInTrash(trashed)).thenReturn(true);
    doReturn(true).when(service).canEditDocument(trashed);
    doReturn(true).when(service).isDocumentMimeSupported(trashed);
    doNothing().when(service).addFilePreferences(eq(trashed), anyString(), anyString());
    doReturn("http://localhost:8080/portal/editor?docId=" + DOC_ID).when(service)
                                                                    .getEditorLink(eq(trashed), anyString(), anyString(), anyInt());
    return trashed;
  }

  private OnlyofficeDocumentEditorPlugin plugin() {
    ResourceBundleService bundles = mock(ResourceBundleService.class);
    when(bundles.getResourceBundle(anyString(), any(Locale.class))).thenReturn(new ListResourceBundle() {
      @Override
      protected Object[][] getContents() {
        return new Object[0][0];
      }
    });
    CometdOnlyofficeService cometd = mock(CometdOnlyofficeService.class);
    when(cometd.getCometdServerPath()).thenReturn("/cometd");
    when(cometd.getUserToken(USER)).thenReturn("token");
    return new OnlyofficeDocumentEditorPlugin(service, bundles, cometd, linkManager);
  }

  /** The failure of the content fetch of the editor session. */
  private RepositoryException contentFailure() throws Exception {
    return assertThrows(RepositoryException.class, () -> service.getContent(USER, "key"));
  }

  /**
   * The content fetch of the editor session answered as a document that does
   * not exist, which no Recycle Bin lets the user view.
   */
  private DocumentNotFoundException contentNotFound() throws Exception {
    return assertThrows(DocumentNotFoundException.class, () -> service.getContent(USER, "key"));
  }

  /**
   * The failure is the one a node that does not exist makes in the same fetch,
   * the lookup of the node failing.
   */
  private void assertAnsweredAsAMissingNode(DocumentNotFoundException failure) throws Exception {
    doThrow(new ItemNotFoundException("gone")).when(service).nodeByUUID(WORKSPACE, DOC_ID);
    DocumentNotFoundException missing = contentNotFound();

    assertEquals(missing.getClass(), failure.getClass());
  }

  private void sessionOfTheUser(Identity identity) throws Exception {
    sessionOfTheUser(identity, DOC_ID);
  }

  private void sessionOfTheUser(Identity identity, String docId) throws Exception {
    CachedEditorConfigStorage storage = mock(CachedEditorConfigStorage.class);
    Config config = mock(Config.class);
    Config.Document document = mock(Config.Document.class);
    // the content is served only for the document key of a configuration
    when(document.getKey()).thenReturn("key");
    when(config.getWorkspace()).thenReturn(WORKSPACE);
    when(config.getDocId()).thenReturn(docId);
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
