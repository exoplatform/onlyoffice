/*
 * Copyright (C) 2026 eXo Platform SAS.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License
 * as published by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <gnu.org/licenses>.
 */
package org.exoplatform.onlyoffice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.locks.ReentrantLock;

import javax.jcr.Node;
import javax.jcr.Property;
import javax.jcr.RepositoryException;
import javax.ws.rs.core.CacheControl;
import javax.ws.rs.core.HttpHeaders;
import javax.ws.rs.core.Response;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import org.exoplatform.container.ExoContainer;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.container.definition.PortalContainerConfig;
import org.exoplatform.container.xml.PortalContainerInfo;
import org.exoplatform.onlyoffice.jpa.storage.cache.CachedEditorConfigStorage;
import org.exoplatform.onlyoffice.rest.EditorService;
import org.exoplatform.portal.localization.LocaleContextInfoUtils;
import org.exoplatform.services.cache.ExoCache;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.cms.documents.security.DocumentKeptInsideRefusedException;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.organization.User;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.MembershipEntry;
import org.exoplatform.social.core.space.model.Space;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import io.meeds.social.space.security.SpaceSecurityAudit;

/**
 * Pins "Keep documents inside the space" in the OnlyOffice editor and viewer
 * and on the editor's download route (eXIP 7.3.0.51, US6, EXO-93225): a
 * document of a space keeping its documents inside opens with neither
 * download nor print, decided at each opening and signed into the token the
 * Document Server reads, and its download by its id is refused with the code
 * of the refusal, logged for the REST channel.
 */
public class OnlyofficeEditorKeptInsideTest {

  private static final String                   SECRET    = "1fRW5pBZu3UIBEdebbpDpKJ4hwExSQoSe97tw8gyYNhqnM1biHb";

  private static final String                   WORKSPACE = "collaboration";

  private static final String                   DOC_ID    = "0123456789abcdef0123456789abcdef";

  private static final String                   PATH      = "/Groups/spaces/team/Documents/report.docx";

  private static final String                   USER      = "john";

  private static final long                     SPACE_ID  = 5L;

  /** A save link a stored config may hold, for the server's save paths only. */
  private static final String                   SAVED_LINK = "https://documentserver.example.org/saved-file";

  private static final Identity                 ADMINISTRATOR =
                                                              new Identity(USER,
                                                                           Set.of(new MembershipEntry("/platform/administrators",
                                                                                                      "member")));

  private OnlyofficeEditorServiceImpl           service;

  private DocumentSpaceGuard                    guard;

  private TrashService                          trashService;

  private CachedEditorConfigStorage             storage;

  private Node                                  node;

  private Space                                 space;

  private MockedStatic<LocaleContextInfoUtils>  locales;

  private ExoContainer                          previousContainer;

  @BeforeEach
  public void setUp() throws Exception {
    // the statics the opening reads from the container find a container that
    // holds only the portal's names
    ExoContainer container = mock(ExoContainer.class);
    PortalContainerInfo containerInfo = mock(PortalContainerInfo.class);
    when(containerInfo.getContainerName()).thenReturn("portal");
    PortalContainerConfig containerConfig = mock(PortalContainerConfig.class);
    when(containerConfig.getRestContextName("portal")).thenReturn("rest");
    when(container.getComponentInstanceOfType(PortalContainerInfo.class)).thenReturn(containerInfo);
    when(container.getComponentInstance(PortalContainerConfig.class)).thenReturn(containerConfig);
    previousContainer = ExoContainerContext.getCurrentContainerIfPresent();
    ExoContainerContext.setCurrentContainer(container);
    locales = mockStatic(LocaleContextInfoUtils.class);

    service = mock(OnlyofficeEditorServiceImpl.class, CALLS_REAL_METHODS);
    trashService = mock(TrashService.class);
    storage = mock(CachedEditorConfigStorage.class);
    set("trashService", trashService);
    set("cachedEditorConfigStorage", storage);
    set("viewerCache", mock(ExoCache.class));
    set("activeLock", new ReentrantLock());
    set("listeners", new ConcurrentLinkedQueue<>());
    set("documentserverUrl", "http://documentserver.example.org");
    set("documentserverSecret", SECRET);
    set("usersPath", "/Users");
    guard = mock(DocumentSpaceGuard.class);
    doReturn(guard).when(service).getDocumentSpaceGuard();
    space = mock(Space.class);
    when(space.getSpaceId()).thenReturn(SPACE_ID);
    node = document();
    doReturn(false).when(service).isSuspendDownloadDocument();
  }

  @AfterEach
  public void tearDown() {
    locales.close();
    ExoContainerContext.setCurrentContainer(previousContainer);
    ConversationState.setCurrent(null);
  }

  /**
   * Row #14: a reader of a protected .docx opened in view mode gets no
   * Download, and gets it back once "Keep documents inside the space" is off.
   * The viewer is built anew at each opening.
   */
  @Test
  public void aReaderOfAProtectedDocumentInViewModeGetsNoDownloadAndGetsItBackOnceTheSettingIsOff() throws Exception {
    keptInside(true);

    Config protectedViewer = viewer();

    assertNull(protectedViewer.getDownloadUrl());
    assertNotNull(protectedViewer.getEditorUrl());
    assertNeitherDownloadedNorPrinted(protectedViewer);
    assertTrue(protectedViewer.getDocument().getPermissions().isEdit());

    keptInside(false);

    Config viewer = viewer();

    // the link is ecms' download link of the document
    assertTrue(viewer.getDownloadUrl().startsWith("http://localhost:8080/"), viewer.getDownloadUrl());
    assertTrue(viewer.getDownloadUrl().endsWith("/contents/download/collaboration/Groups/spaces/team/Documents/report.docx"),
               viewer.getDownloadUrl());
    assertTrue(viewer.getDocument().getPermissions().isDownload());
    assertTrue(viewer.getDocument().getPermissions().isPrint());
    assertTrue(signedPermissions(viewer).get("download"));
    assertTrue(signedPermissions(viewer).get("print"));
  }

  /**
   * A visitor, or a reader who cannot browse the folder, downloads by the
   * document's id from the link of the viewer: a protected document's viewer
   * holds none to give them.
   */
  @Test
  public void theViewerOfAProtectedDocumentGivesNoDownloadLinkToAVisitorOrAReaderWithoutItsLocation() throws Exception {
    keptInside(true);

    Config protectedViewer = viewer();

    assertNull(Config.forViewer(protectedViewer, null).getDownloadUrl());
    assertNull(Config.forViewer(protectedViewer, USER).getDownloadUrl());
    assertNull(protectedViewer.forReaderWithoutLocation().getDownloadUrl());
  }

  /**
   * A document whose space cannot be read is opened, its download and print
   * turned off.
   */
  @Test
  public void aViewerWhoseSpaceCannotBeReadIsOpenedWithoutDownloadNorPrint() throws Exception {
    for (Exception failure : new Exception[] { new RepositoryException("unreadable"), new IllegalStateException("unreadable") }) {
      when(guard.getKeptInsideSpace(eq(node), anyMap())).thenThrow(failure);

      Config viewer = viewer();

      assertNull(viewer.getDownloadUrl(), failure.getClass().getName());
      assertNeitherDownloadedNorPrinted(viewer);
    }
  }

  /**
   * A deleted document of a protected space, viewed from its Recycle Bin, is
   * only read, as any document of a Recycle Bin: no download link, no
   * download, no print.
   */
  @Test
  public void aDeletedDocumentOfAProtectedSpaceViewedFromItsRecycleBinIsNeitherDownloadedNorPrinted() throws Exception {
    keptInside(true);
    when(trashService.isInTrash(node)).thenReturn(true);

    Config viewer = viewer();

    assertNull(viewer.getDownloadUrl());
    assertNull(viewer.getEditorUrl());
    assertNeitherDownloadedNorPrinted(viewer);
    assertFalse(viewer.getDocument().getPermissions().isEdit());
  }

  /** Print is off in edit mode, and so is download; the document is edited. */
  @Test
  public void aProtectedDocumentOpenedInEditModeIsEditedButNeitherDownloadedNorPrinted() throws Exception {
    keptInside(true);

    Config editor = newEditor(OnlyofficeEditorService.EDIT_MODE);

    assertNeitherDownloadedNorPrinted(editor);
    assertTrue(editor.getDocument().getPermissions().isEdit());
    assertTrue(signedPermissions(editor).get("edit"));
  }

  /** A form is filled, neither downloaded nor printed. */
  @Test
  public void aProtectedFormOpenedToBeFilledIsFilledButNeitherDownloadedNorPrinted() throws Exception {
    keptInside(true);

    Config editor = newEditor(OnlyofficeEditorService.FILLFORM_MODE);

    assertNeitherDownloadedNorPrinted(editor);
    assertTrue(editor.getDocument().getPermissions().isFillForms());
    assertFalse(editor.getDocument().getPermissions().isEdit());
  }

  /**
   * While the administrator suspends the download, a protected document is
   * still not printed: the space's setting decides first.
   */
  @Test
  public void aProtectedDocumentIsNotPrintedWhileTheDownloadIsSuspended() throws Exception {
    keptInside(true);
    doReturn(true).when(service).isSuspendDownloadDocument();

    Config editor = newEditor(OnlyofficeEditorService.EDIT_MODE);

    assertNeitherDownloadedNorPrinted(editor);
    assertTrue(editor.getDocument().getPermissions().isEdit());
  }

  /**
   * While the administrator suspends the download, a document outside such a
   * space is edited without download and still printed, as before.
   */
  @Test
  public void aDocumentIsEditedWithoutDownloadWhileTheDownloadIsSuspended() throws Exception {
    keptInside(false);
    doReturn(true).when(service).isSuspendDownloadDocument();

    Config editor = newEditor(OnlyofficeEditorService.EDIT_MODE);

    assertFalse(editor.getDocument().getPermissions().isDownload());
    assertFalse(signedPermissions(editor).get("download"));
    assertTrue(editor.getDocument().getPermissions().isPrint());
    assertTrue(editor.getDocument().getPermissions().isEdit());
  }

  /**
   * An editor opened again gets the download decided for that opening: off
   * once the setting is on, back once it is off, and the token the Document
   * Server reads says the same.
   */
  @Test
  public void anEditorOpenedAgainGetsTheDownloadDecidedForThatOpening() throws Exception {
    Config existing = editorBuilder(OnlyofficeEditorService.EDIT_MODE).build();
    doReturn(existing).when(service).getEditor(USER, DOC_ID, true);
    keptInside(true);

    Config protectedEditor = editor();

    assertSame(existing, protectedEditor);
    assertNeitherDownloadedNorPrinted(protectedEditor);
    assertTrue(protectedEditor.getDocument().getPermissions().isEdit());

    keptInside(false);

    Config editor = editor();

    assertTrue(editor.getDocument().getPermissions().isDownload());
    assertTrue(editor.getDocument().getPermissions().isPrint());
    assertTrue(signedPermissions(editor).get("download"));
    assertTrue(signedPermissions(editor).get("print"));
    verify(storage, times(2)).saveConfig(eq(DOC_ID), eq(existing), eq(false));
  }

  /**
   * A form opened again while protected keeps being filled: the form filling
   * is kept, the download and print are off.
   */
  @Test
  public void aFormOpenedAgainWhileProtectedKeepsBeingFilled() throws Exception {
    Config existing = editorBuilder(OnlyofficeEditorService.FILLFORM_MODE).build();
    doReturn(existing).when(service).getEditor(USER, DOC_ID, true);
    keptInside(true);

    Config editor = editor();

    assertNeitherDownloadedNorPrinted(editor);
    assertTrue(editor.getDocument().getPermissions().isFillForms());
    assertTrue(signedPermissions(editor).get("fillForms"));

    keptInside(false);

    assertTrue(editor().getDocument().getPermissions().isDownload());
    assertTrue(editor.getDocument().getPermissions().isFillForms());
  }

  /**
   * The editor another opening created meanwhile, which this opening joins, is
   * decided for this opening as well.
   */
  @Test
  public void anEditorCreatedMeanwhileIsDecidedForThisOpening() throws Exception {
    Config joined = editorBuilder(OnlyofficeEditorService.EDIT_MODE).build();
    doReturn(null, joined).when(service).getEditor(USER, DOC_ID, true);
    when(storage.getActiveConfigsByDocId(DOC_ID)).thenReturn(Map.of("mary", joined));
    keptInside(true);

    Config editor = editor();

    assertSame(joined, editor);
    assertNeitherDownloadedNorPrinted(editor);
  }

  /**
   * While the administrator suspends the download, an editor opened again is
   * edited without download, and the token says so.
   */
  @Test
  public void anEditorOpenedAgainWhileTheDownloadIsSuspendedIsSignedWithoutDownload() throws Exception {
    Config existing = editorBuilder(OnlyofficeEditorService.EDIT_MODE).build();
    doReturn(existing).when(service).getEditor(USER, DOC_ID, true);
    keptInside(false);
    doReturn(true).when(service).isSuspendDownloadDocument();

    Config editor = editor();

    assertFalse(editor.getDocument().getPermissions().isDownload());
    assertFalse(signedPermissions(editor).get("download"));
    assertTrue(editor.getDocument().getPermissions().isPrint());
  }

  /**
   * A replicated config keeps its permissions: a protected one is not read
   * back with the download.
   */
  @Test
  public void aReplicatedConfigKeepsTheProtectedPermissions() throws Exception {
    for (String mode : List.of(OnlyofficeEditorService.EDIT_MODE, OnlyofficeEditorService.FILLFORM_MODE)) {
      Config config = editorBuilder(mode).keptInside(true).build();

      Config replica = replicate(config);

      assertEquals(config.getDocument().getPermissions().getClass(), replica.getDocument().getPermissions().getClass(), mode);
      assertNeitherDownloadedNorPrinted(replica);
    }
  }

  /**
   * The permissions of an opening, decided for every combination: a document
   * neither edited nor filled is only read; a protected one is edited or
   * filled as otherwise, never downloaded nor printed; a suspended download
   * keeps the print.
   */
  @Test
  public void thePermissionsOfAnOpeningAreDecidedProtectionFirst() {
    for (boolean fillForms : new boolean[] { false, true }) {
      for (boolean edit : new boolean[] { false, true }) {
        for (boolean suspended : new boolean[] { false, true }) {
          Config.Document.Permissions kept = Config.Document.Permissions.of(fillForms, edit, suspended, true);
          String which = "fill " + fillForms + ", edit " + edit + ", suspended " + suspended;
          assertFalse(kept.isDownload(), which);
          assertFalse(kept.isPrint(), which);
          assertEquals(fillForms, kept.isFillForms(), which);
          assertEquals(edit && !fillForms, kept.isEdit(), which);
          Config.Document.Permissions free = Config.Document.Permissions.of(fillForms, edit, suspended, false);
          if (!fillForms && !edit) {
            assertInstanceOf(Config.Document.NoPermissions.class, free, which);
          } else if (suspended) {
            assertInstanceOf(Config.Document.EditRestrictedPermissions.class, free, which);
          } else {
            assertTrue(free.isDownload(), which);
          }
        }
      }
    }
  }

  /**
   * The token the Document Server reads is signed again over the permissions
   * decided for an opening.
   */
  @Test
  public void thePermissionsOfAnOpeningAreSignedIntoTheToken() throws Exception {
    Config config = editorBuilder(OnlyofficeEditorService.EDIT_MODE).build();
    String token = config.getToken();
    assertTrue(signedPermissions(config).get("download"));

    config.setPermissions(Config.Document.Permissions.of(false, true, false, true), SECRET);

    assertNotEquals(token, config.getToken());
    assertFalse(signedPermissions(config).get("download"));
    assertFalse(signedPermissions(config).get("print"));
  }

  /** G1: the download by id of a protected document is refused before its content is read. */
  @Test
  public void theDownloadOfAProtectedDocumentByItsIdIsRefusedBeforeItsContentIsRead() throws Exception {
    Property data = storedContent();
    DocumentKeptInsideRefusedException refusal = refusal();
    doThrow(refusal).when(guard).checkCanDownload(node, DocumentSpaceGuard.DOWNLOAD_ACTION);

    DocumentKeptInsideRefusedException refused = assertThrows(DocumentKeptInsideRefusedException.class,
                                                               () -> service.getDocumentContent(WORKSPACE, DOC_ID));

    assertSame(refusal, refused);
    verify(data, never()).getStream();
  }

  /** G1: a version of a protected document is refused as the document is. */
  @Test
  public void theDownloadOfAVersionOfAProtectedDocumentIsRefused() throws Exception {
    Node version = mock(Node.class, RETURNS_DEEP_STUBS);
    Property primaryType = mock(Property.class);
    when(primaryType.getString()).thenReturn("nt:file");
    when(version.isNodeType("nt:frozenNode")).thenReturn(true);
    when(version.hasProperty("jcr:frozenPrimaryType")).thenReturn(true);
    when(version.getProperty("jcr:frozenPrimaryType")).thenReturn(primaryType);
    when(version.getProperty("jcr:frozenUuid").getString()).thenReturn(DOC_ID);
    when(version.getSession().getNodeByUUID(DOC_ID)).thenReturn(node);
    doReturn(version).when(service).getDocumentById(WORKSPACE, "version");
    doThrow(refusal()).when(guard).checkCanDownload(version, DocumentSpaceGuard.DOWNLOAD_ACTION);

    assertThrows(DocumentKeptInsideRefusedException.class, () -> service.getDocumentContent(WORKSPACE, "version"));

    verify(version, never()).getNode("jcr:content");
  }

  /**
   * G1 while the administrator suspends downloads: a protected document is
   * still refused with the code of its space, so that its refusal is logged;
   * a readable document of a readable space gets the suspension's refusal; an
   * unreadable space fails closed and an unreadable id is not found. No
   * content is read.
   */
  @Test
  public void aProtectedDocumentIsRefusedByItsSpaceWhileTheDownloadIsSuspended() throws Exception {
    Property data = storedContent();
    doReturn(true).when(service).isSuspendDownloadDocument();
    DocumentKeptInsideRefusedException refusal = refusal();
    doThrow(refusal).when(guard).checkCanDownload(node, DocumentSpaceGuard.DOWNLOAD_ACTION);

    assertSame(refusal, assertThrows(DocumentKeptInsideRefusedException.class, () -> service.getDocumentContent(WORKSPACE, DOC_ID)));

    doNothing().when(guard).checkCanDownload(node, DocumentSpaceGuard.DOWNLOAD_ACTION);
    IllegalAccessException suspended = assertThrows(IllegalAccessException.class,
                                                    () -> service.getDocumentContent(WORKSPACE, DOC_ID));

    assertFalse(suspended instanceof DocumentKeptInsideRefusedException);

    // a space whose path the guard cannot read fails closed (500), an id the caller cannot read is not found, as ever
    doThrow(new RepositoryException("unreadable")).when(guard).checkCanDownload(node, DocumentSpaceGuard.DOWNLOAD_ACTION);
    assertEquals(OnlyofficeEditorException.class,
                 assertThrows(OnlyofficeEditorException.class, () -> service.getDocumentContent(WORKSPACE, DOC_ID)).getClass());
    doThrow(new DocumentNotFoundException("gone")).when(service).getDocumentById(WORKSPACE, "gone");
    assertThrows(DocumentNotFoundException.class, () -> service.getDocumentContent(WORKSPACE, "gone"));
    verify(data, never()).getStream();
  }

  /** G1: without the setting, the download by id is served. */
  @Test
  public void theDownloadOfADocumentByItsIdIsServedWithoutTheSetting() throws Exception {
    storedContent();

    DocumentContent content = service.getDocumentContent(WORKSPACE, DOC_ID);

    assertEquals("abc", new String(content.getData().readAllBytes(), StandardCharsets.UTF_8));
    verify(guard).checkCanDownload(node, DocumentSpaceGuard.DOWNLOAD_ACTION);
  }

  /**
   * G1 on the route: 403 with the code of the refusal, never stored, and the
   * refusal logged once for the REST channel with its caller.
   */
  @Test
  public void theDownloadRouteAnswersTheRefusalCodeAndLogsItForTheRestChannel() throws Exception {
    ConversationState.setCurrent(new ConversationState(new Identity(USER)));
    OnlyofficeEditorService editors = mock(OnlyofficeEditorService.class);
    when(editors.getDocumentContent(WORKSPACE, DOC_ID)).thenThrow(refusal());

    try (MockedStatic<SpaceSecurityAudit> audit = mockStatic(SpaceSecurityAudit.class)) {
      Response response = new EditorService(editors).download(WORKSPACE, DOC_ID);

      assertEquals(403, response.getStatus());
      assertEquals("{\"error\":\"" + DocumentSpaceGuard.KEPT_INSIDE_DOWNLOAD + "\"}", response.getEntity());
      CacheControl cacheControl = (CacheControl) response.getMetadata().getFirst(HttpHeaders.CACHE_CONTROL);
      assertTrue(cacheControl.isNoStore() && cacheControl.isPrivate());
      audit.verify(() -> SpaceSecurityAudit.actionRefused(SPACE_ID,
                                                          DOC_ID,
                                                          DocumentSpaceGuard.DOWNLOAD_ACTION,
                                                          USER,
                                                          "REST"),
                   times(1));
    }
  }

  /** The suspension of the download keeps its own answer, and is not logged as a space's refusal. */
  @Test
  public void theDownloadRouteKeepsItsAnswerToASuspendedDownload() throws Exception {
    OnlyofficeEditorService editors = mock(OnlyofficeEditorService.class);
    when(editors.getDocumentContent(WORKSPACE, DOC_ID)).thenThrow(new IllegalAccessException("suspended"));

    try (MockedStatic<SpaceSecurityAudit> audit = mockStatic(SpaceSecurityAudit.class)) {
      Response response = new EditorService(editors).download(WORKSPACE, DOC_ID);

      assertEquals(403, response.getStatus());
      assertEquals("{\"error\":\"Download is not allowed\"}", response.getEntity());
      audit.verifyNoInteractions();
    }
  }

  /**
   * Whatever save link the stored config holds, the configuration and the
   * token a browser receives carry none, whether the token is signed again for
   * the opening or not; the stored config keeps it for the save paths.
   */
  @Test
  public void aBrowserPageAndItsTokenCarryNoSaveLinkOfTheStoredConfig() throws Exception {
    for (boolean protectedDocument : new boolean[] { true, false }) {
      for (boolean location : new boolean[] { true, false }) {
        String which = "protected " + protectedDocument + ", location " + location;
        Config existing = editorBuilder(OnlyofficeEditorService.EDIT_MODE).canAccessDocumentLocation(location).build();
        existing.getEditorConfig().getUser().setDownloadLink(SAVED_LINK);
        doReturn(existing).when(service).getEditor(USER, DOC_ID, true);
        doReturn(location).when(service).canAccessDocumentLocation(eq(node), nullable(String.class));
        keptInside(protectedDocument);

        Config page = Config.forEditor(editor());

        assertFalse(page.toJSON().contains(SAVED_LINK), which);
        assertNull(page.getEditorConfig().getUser().getDownloadLink(), which);
        assertNull(signedUser(page).get("downloadLink"), which);
        assertEquals(USER, signedUser(page).get("id"), which);
        assertEquals(SAVED_LINK, existing.getEditorConfig().getUser().getDownloadLink(), which);
      }
    }
  }

  /**
   * A viewer's configuration given to a user or a visitor carries no save link
   * either. No viewer configuration holds one today, each opening building
   * its own: the pin holds the strip of Config#forViewer for one that would.
   */
  @Test
  public void aViewerPageCarriesNoSaveLinkOfItsConfig() throws Exception {
    keptInside(false);
    Config viewer = viewer();
    viewer.getEditorConfig().getUser().setDownloadLink(SAVED_LINK);

    for (String remoteUser : new String[] { USER, null }) {
      Config page = Config.forViewer(viewer, remoteUser);

      assertFalse(page.toJSON().contains(SAVED_LINK), String.valueOf(remoteUser));
      assertNull(page.getEditorConfig().getUser().getDownloadLink(), String.valueOf(remoteUser));
    }
  }

  /** "Admins are not exempt": an administrator's viewer and editor of a protected document give no download nor print. */
  @Test
  public void anAdministratorOpensAProtectedDocumentWithoutDownloadNorPrint() throws Exception {
    ConversationState.setCurrent(new ConversationState(ADMINISTRATOR));
    keptInside(true);

    Config viewer = viewer();
    Config editor = newEditor(OnlyofficeEditorService.EDIT_MODE);

    assertNull(viewer.getDownloadUrl());
    assertNeitherDownloadedNorPrinted(viewer);
    assertNeitherDownloadedNorPrinted(editor);
  }

  /** "Admins are not exempt": an administrator downloads no protected document by its id. */
  @Test
  public void anAdministratorDownloadsNoProtectedDocumentByItsId() throws Exception {
    ConversationState.setCurrent(new ConversationState(ADMINISTRATOR));
    Property data = storedContent();
    doThrow(refusal()).when(guard).checkCanDownload(node, DocumentSpaceGuard.DOWNLOAD_ACTION);

    assertThrows(DocumentKeptInsideRefusedException.class, () -> service.getDocumentContent(WORKSPACE, DOC_ID));

    verify(data, never()).getStream();
  }

  /**
   * A document of the trash, which only an administrator reads by its id, is
   * refused to them as the space it was deleted from decides; a member does
   * not find it.
   */
  @Test
  public void anAdministratorDownloadsNoProtectedDocumentOfTheTrashByItsId() throws Exception {
    Property data = storedContent();
    doCallRealMethod().when(service).getDocumentById(WORKSPACE, DOC_ID);
    doReturn(node).when(service).findDocumentById(WORKSPACE, DOC_ID);
    when(trashService.isInTrash(node)).thenReturn(true);
    doThrow(refusal()).when(guard).checkCanDownload(node, DocumentSpaceGuard.DOWNLOAD_ACTION);

    ConversationState.setCurrent(new ConversationState(new Identity(USER)));
    assertThrows(DocumentNotFoundException.class, () -> service.getDocumentContent(WORKSPACE, DOC_ID));

    ConversationState.setCurrent(new ConversationState(ADMINISTRATOR));
    assertThrows(DocumentKeptInsideRefusedException.class, () -> service.getDocumentContent(WORKSPACE, DOC_ID));

    verify(data, never()).getStream();
  }

  private void keptInside(boolean keptInside) throws RepositoryException {
    when(guard.getKeptInsideSpace(eq(node), anyMap())).thenReturn(keptInside ? space : null);
  }

  private Config viewer() throws Exception {
    doReturn(node).when(service).viewableNode(WORKSPACE, DOC_ID, USER);
    return service.createViewer("http", "localhost", 8080, USER, WORKSPACE, DOC_ID);
  }

  private Config newEditor(String mode) throws Exception {
    doReturn(null).when(service).getEditor(USER, DOC_ID, true);
    when(storage.getActiveConfigsByDocId(DOC_ID)).thenReturn(Collections.emptyMap());
    return service.createEditor("http", "localhost", 8080, USER, WORKSPACE, DOC_ID, mode);
  }

  private Config editor() throws Exception {
    return service.createEditor("http", "localhost", 8080, USER, WORKSPACE, DOC_ID, OnlyofficeEditorService.EDIT_MODE);
  }

  private Config.Builder editorBuilder(String mode) {
    return Config.editor("http://documentserver.example.org", "word", WORKSPACE, PATH, DOC_ID)
                 .generateUrls("http://localhost:8080/rest")
                 .key("a1b2c3d4e5f6")
                 .title("report.docx")
                 .fileType("docx")
                 .owner(USER)
                 .userId(USER)
                 .userName("John")
                 .lang("en")
                 .mode(mode)
                 .displayPath("team / report.docx")
                 .comment("")
                 .drive("team")
                 .folder("Documents")
                 .editorUrl("http://localhost:8080/portal/oeditor?docId=" + DOC_ID)
                 .secret(SECRET);
  }

  /** A protected or free .docx of a space drive, opened by a user who may edit it. */
  private Node document() throws Exception {
    Node document = mock(Node.class, RETURNS_DEEP_STUBS);
    when(document.getPath()).thenReturn(PATH);
    when(document.isNodeType("nt:file")).thenReturn(true);
    when(document.getParent().getName()).thenReturn("Documents");
    when(document.getSession().getWorkspace().getName()).thenReturn(WORKSPACE);
    User user = mock(User.class);
    when(user.getUserName()).thenReturn(USER);
    when(user.getDisplayName()).thenReturn("John");
    doReturn(user).when(service).getUser(USER);
    doReturn(document).when(service).getDocumentById(WORKSPACE, DOC_ID);
    doNothing().when(service).cleanupExpiredClosedConfigs();
    doReturn(true).when(service).canEditDocument(document);
    doReturn("docx").when(service).fileType(document);
    doReturn("word").when(service).documentType("docx");
    doReturn("report.docx").when(service).nodeTitle(document);
    doReturn(Calendar.getInstance()).when(service).nodeCreated(document);
    doReturn("team / report.docx").when(service).getDisplayPath(eq(document), nullable(String.class));
    doReturn("").when(service).nodeComment(document);
    doReturn("team").when(service).getDrive(document);
    doReturn(true).when(service).canRenameDocument(document);
    doReturn("John").when(service).getLastModifier(document);
    doReturn("2026-12-21").when(service).getLastModified(document);
    doReturn("/portal/oeditor?docId=" + DOC_ID).when(service).editorURLPath(DOC_ID);
    doReturn("/portal/dw/documents?path=report.docx").when(service).explorerLink(PATH);
    doReturn(true).when(service).canAccessDocumentLocation(eq(document), nullable(String.class));
    return document;
  }

  /** The stored content of the document, whose stream the test tells was read or not. */
  private Property storedContent() throws Exception {
    Node content = mock(Node.class);
    Property data = mock(Property.class);
    when(data.getStream()).thenReturn(new ByteArrayInputStream("abc".getBytes(StandardCharsets.UTF_8)));
    when(content.getProperty("jcr:data")).thenReturn(data);
    when(content.hasProperty("jcr:mimeType")).thenReturn(false);
    when(node.getNode("jcr:content")).thenReturn(content);
    when(node.isNodeType("nt:frozenNode")).thenReturn(false);
    when(node.hasProperty("exo:title")).thenReturn(false);
    when(node.getName()).thenReturn("report.docx");
    return data;
  }

  private static DocumentKeptInsideRefusedException refusal() {
    return new DocumentKeptInsideRefusedException(DocumentSpaceGuard.KEPT_INSIDE_DOWNLOAD,
                                                  SPACE_ID,
                                                  DOC_ID,
                                                  DocumentSpaceGuard.DOWNLOAD_ACTION);
  }

  private static void assertNeitherDownloadedNorPrinted(Config config) {
    assertFalse(config.getDocument().getPermissions().isDownload());
    assertFalse(config.getDocument().getPermissions().isPrint());
    Map<String, Boolean> signed = signedPermissions(config);
    assertFalse(signed.get("download"), "the token the Document Server reads gives the download");
    assertFalse(signed.get("print"), "the token the Document Server reads gives the print");
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> signedUser(Config config) {
    Map<String, Object> editorConfig = claims(config).get("editorConfig", Map.class);
    return (Map<String, Object>) editorConfig.get("user");
  }

  private static Claims claims(Config config) {
    return Jwts.parser()
               .verifyWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
               .build()
               .parseSignedClaims(config.getToken())
               .getPayload();
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Boolean> signedPermissions(Config config) {
    Map<String, Object> document = claims(config).get("document", Map.class);
    return (Map<String, Boolean>) document.get("permissions");
  }

  private static Config replicate(Config config) throws Exception {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
      config.writeExternal(out);
    }
    Config replica = new Config();
    try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
      replica.readExternal(in);
    }
    return replica;
  }

  private void set(String name, Object value) throws Exception {
    Field field = OnlyofficeEditorServiceImpl.class.getDeclaredField(name);
    field.setAccessible(true);
    field.set(service, value);
  }
}
