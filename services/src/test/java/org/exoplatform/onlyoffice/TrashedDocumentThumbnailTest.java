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
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Set;
import java.util.concurrent.Callable;

import javax.jcr.Node;
import javax.jcr.Property;
import javax.jcr.RepositoryException;
import javax.jcr.Session;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.portal.config.UserACL;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.MembershipEntry;

/**
 * The thumbnail of a document in the trash, and the permission to read it, are
 * given to the platform administrators only, until it is restored (EXO-93306).
 */
public class TrashedDocumentThumbnailTest {

  private static final String                       FILE_ID       = "file-id";

  private static final String                       VERSION_ID    = "version-id";

  private static final String                       USER          = "john";

  private static final Identity                     MEMBER        = new Identity(USER);

  private static final Identity                     ADMINISTRATOR = new Identity(USER,
                                                                                 Set.of(new MembershipEntry("/platform/administrators",
                                                                                                            "member")));

  private MockedStatic<CommonsUtils>                commonsUtils;

  private MockedStatic<OfficeDocumentsThumbnailPlugin> plugin;

  private UserACL                                   userAcl;

  private TrashService                              trashService;

  private OnlyofficeEditorService                   editorService;

  private Node                                      file;

  private Session                                   session;

  private OfficeDocumentsThumbnailPlugin            thumbnail;

  @Before
  public void setUp() throws Exception {
    userAcl = mock(UserACL.class);
    when(userAcl.getUserIdentity(USER)).thenReturn(MEMBER);
    trashService = mock(TrashService.class);
    editorService = mock(OnlyofficeEditorService.class);
    file = mock(Node.class);
    Property title = mock(Property.class);
    when(title.getString()).thenReturn("report.docx");
    when(file.getProperty("exo:title")).thenReturn(title);
    session = mock(Session.class);
    when(session.getNodeByUUID(FILE_ID)).thenReturn(file);
    SessionProvider provider = mock(SessionProvider.class);
    when(provider.getSession(eq("collaboration"), any())).thenReturn(session);
    when(editorService.convertNodeContent(file, "jpeg", "docx", USER)).thenReturn(new byte[] { 1 });

    commonsUtils = mockStatic(CommonsUtils.class);
    commonsUtils.when(() -> CommonsUtils.getService(UserACL.class)).thenReturn(userAcl);
    commonsUtils.when(() -> CommonsUtils.getService(RepositoryService.class)).thenReturn(mock(RepositoryService.class));
    commonsUtils.when(() -> CommonsUtils.getService(TrashService.class)).thenReturn(trashService);
    commonsUtils.when(() -> CommonsUtils.getService(OnlyofficeEditorService.class)).thenReturn(editorService);
    plugin = mockStatic(OfficeDocumentsThumbnailPlugin.class, CALLS_REAL_METHODS);
    plugin.when(() -> OfficeDocumentsThumbnailPlugin.getUserSessionProvider(any(), any())).thenReturn(provider);
    thumbnail = new OfficeDocumentsThumbnailPlugin();
  }

  @After
  public void tearDown() {
    plugin.close();
    commonsUtils.close();
  }

  @Test
  public void theThumbnailOfADocumentOutsideTheTrashIsGiven() throws Exception {
    assertNotNull(notAnsweredAsMissing(() -> thumbnail.getImage(FILE_ID, USER)));
    assertTrue(thumbnail.hasAccessPermission(FILE_ID, USER));
  }

  @Test
  public void theThumbnailOfADocumentInTheTrashIsAnsweredAsAMissingFileToAUserWhoIsNotAnAdministrator() throws Exception {
    when(trashService.isInTrash(file)).thenReturn(true);

    ObjectNotFoundException refused = assertThrows(ObjectNotFoundException.class, () -> thumbnail.getImage(FILE_ID, USER));

    assertEquals("File with id " + FILE_ID + " not found", refused.getMessage());
    verify(editorService, never()).convertNodeContent(any(), anyString(), anyString(), anyString());
  }

  @Test
  public void theThumbnailOfADocumentInTheTrashIsGivenToAPlatformAdministrator() throws Exception {
    when(trashService.isInTrash(file)).thenReturn(true);
    when(userAcl.getUserIdentity(USER)).thenReturn(ADMINISTRATOR);

    assertNotNull(notAnsweredAsMissing(() -> thumbnail.getImage(FILE_ID, USER)));
  }

  @Test
  public void theThumbnailOfADocumentThatCannotBeTestedForTheTrashIsAnsweredAsAMissingFile() throws Exception {
    when(trashService.isInTrash(file)).thenThrow(new RepositoryException("down"));

    assertThrows(ObjectNotFoundException.class, () -> thumbnail.getImage(FILE_ID, USER));
    verify(editorService, never()).convertNodeContent(any(), anyString(), anyString(), anyString());
  }

  @Test
  public void theAccessPermissionOnADocumentThatCannotBeTestedForTheTrashIsRefusedToAUserWhoIsNotAnAdministrator() throws Exception {
    when(trashService.isInTrash(file)).thenThrow(new RepositoryException("down"));

    assertFalse(answeredWithoutFailure(() -> thumbnail.hasAccessPermission(FILE_ID, USER)));
  }

  @Test
  public void theAccessPermissionOnADocumentInTheTrashIsRefusedToAUserWhoIsNotAnAdministrator() throws Exception {
    when(trashService.isInTrash(file)).thenReturn(true);

    assertFalse(thumbnail.hasAccessPermission(FILE_ID, USER));
  }

  @Test
  public void theAccessPermissionOnADocumentInTheTrashIsGivenToAPlatformAdministrator() throws Exception {
    when(trashService.isInTrash(file)).thenReturn(true);
    when(userAcl.getUserIdentity(USER)).thenReturn(ADMINISTRATOR);

    assertTrue(thumbnail.hasAccessPermission(FILE_ID, USER));
  }

  /**
   * The thumbnail of a version is given as the one of the file it versions is.
   */
  @Test
  public void theThumbnailOfAVersionOfADocumentInTheTrashIsAnsweredAsAMissingFileToAUserWhoIsNotAnAdministrator() throws Exception {
    versionOfTheFile();
    when(trashService.isInTrash(file)).thenReturn(true);

    ObjectNotFoundException refused = assertThrows(ObjectNotFoundException.class, () -> thumbnail.getImage(VERSION_ID, USER));

    assertEquals("File with id " + VERSION_ID + " not found", refused.getMessage());
    verify(editorService, never()).convertNodeContent(any(), anyString(), anyString(), anyString());
  }

  @Test
  public void theThumbnailOfAVersionOfADocumentInTheTrashIsGivenToAPlatformAdministrator() throws Exception {
    versionOfTheFile();
    when(trashService.isInTrash(file)).thenReturn(true);
    when(userAcl.getUserIdentity(USER)).thenReturn(ADMINISTRATOR);

    assertNotNull(notAnsweredAsMissing(() -> thumbnail.getImage(VERSION_ID, USER)));
  }

  @Test
  public void theAccessPermissionOnAVersionOfADocumentInTheTrashIsRefusedToAUserWhoIsNotAnAdministrator() throws Exception {
    versionOfTheFile();
    when(trashService.isInTrash(file)).thenReturn(true);

    assertFalse(thumbnail.hasAccessPermission(VERSION_ID, USER));
  }

  @Test
  public void theAccessPermissionOnAVersionOfADocumentInTheTrashIsGivenToAPlatformAdministrator() throws Exception {
    versionOfTheFile();
    when(trashService.isInTrash(file)).thenReturn(true);
    when(userAcl.getUserIdentity(USER)).thenReturn(ADMINISTRATOR);

    assertTrue(thumbnail.hasAccessPermission(VERSION_ID, USER));
  }

  @Test
  public void theThumbnailAndTheAccessPermissionOnAVersionOfADocumentOutsideTheTrashAreGiven() throws Exception {
    versionOfTheFile();

    assertNotNull(notAnsweredAsMissing(() -> thumbnail.getImage(VERSION_ID, USER)));
    assertTrue(thumbnail.hasAccessPermission(VERSION_ID, USER));
  }

  /** A version of the file, found by its id. */
  private Node versionOfTheFile() throws Exception {
    Node version = mock(Node.class);
    Property title = mock(Property.class);
    when(title.getString()).thenReturn("report.docx");
    when(version.getProperty("exo:title")).thenReturn(title);
    Property fileId = mock(Property.class);
    when(fileId.getString()).thenReturn(FILE_ID);
    when(version.isNodeType("nt:frozenNode")).thenReturn(true);
    when(version.getProperty("jcr:frozenUuid")).thenReturn(fileId);
    when(version.getSession()).thenReturn(session);
    when(session.getNodeByUUID(VERSION_ID)).thenReturn(version);
    when(editorService.convertNodeContent(version, "jpeg", "docx", USER)).thenReturn(new byte[] { 1 });
    return version;
  }

  /** What a check answers; a check that fails instead of answering fails the test by assertion. */
  private static boolean answeredWithoutFailure(Callable<Boolean> call) throws Exception {
    try {
      return call.call();
    } catch (RuntimeException e) {
      throw new AssertionError("the check must answer, it failed with " + e, e);
    }
  }

  /** The result of a call the user is entitled to: being answered as for a missing document is a failed assertion. */
  private static <T> T notAnsweredAsMissing(Callable<T> call) throws Exception {
    try {
      return call.call();
    } catch (ObjectNotFoundException e) {
      throw new AssertionError("answered as for a missing document: " + e.getMessage(), e);
    }
  }
}
