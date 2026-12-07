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

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Set;

import javax.jcr.AccessDeniedException;
import javax.jcr.ItemNotFoundException;
import javax.jcr.Node;
import javax.jcr.PathNotFoundException;
import javax.jcr.Property;
import javax.jcr.RepositoryException;
import javax.jcr.Session;

import org.junit.Before;
import org.junit.Test;

import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.MembershipEntry;

/**
 * A version of a document is tested on the document it versions, and given to
 * the platform administrators only when that document cannot be found; a
 * document that cannot be tested is taken for one in the trash (EXO-93306).
 */
public class TrashedDocumentAccessTest {

  private static final Identity ADMINISTRATOR = new Identity("john",
                                                             Set.of(new MembershipEntry("/platform/administrators", "member")));

  private static final Identity MEMBER        = new Identity("john");

  private TrashService          trashService;

  private Session               session;

  private Node                  document;

  private Node                  version;

  @Before
  public void setUp() throws Exception {
    trashService = mock(TrashService.class);
    session = mock(Session.class);
    document = mock(Node.class);
    version = mock(Node.class);
    when(version.isNodeType("nt:frozenNode")).thenReturn(true);
    Property documentId = mock(Property.class);
    when(documentId.getString()).thenReturn("document-uuid");
    when(version.getProperty("jcr:frozenUuid")).thenReturn(documentId);
    when(version.getSession()).thenReturn(session);
    when(session.getNodeByUUID("document-uuid")).thenReturn(document);
  }

  @Test
  public void aDocumentInTheTrashIsHiddenFromAnyoneButAnAdministrator() throws Exception {
    when(trashService.isInTrash(document)).thenReturn(true);

    assertTrue("a user", hidden(document, MEMBER));
    assertTrue("no identity", hidden(document, null));
    assertFalse("an administrator", hidden(document, ADMINISTRATOR));
  }

  @Test
  public void aDocumentOutsideTheTrashIsHiddenFromNoOne() throws Exception {
    assertFalse("a user", hidden(document, MEMBER));
    assertFalse("no identity", hidden(document, null));
  }

  @Test
  public void aVersionOfADocumentInTheTrashIsHiddenFromAnyoneButAnAdministrator() throws Exception {
    when(trashService.isInTrash(document)).thenReturn(true);

    assertTrue("a user", hidden(version, MEMBER));
    assertTrue("no identity", hidden(version, null));
    assertFalse("an administrator", hidden(version, ADMINISTRATOR));
  }

  @Test
  public void aVersionOfADocumentOutsideTheTrashIsHiddenFromNoOne() throws Exception {
    assertFalse("a user", hidden(version, MEMBER));
    assertFalse("no identity", hidden(version, null));
  }

  @Test
  public void aVersionIsTestedOnTheDocumentItVersionsAndNotOnItself() throws Exception {
    when(trashService.isInTrash(document)).thenReturn(true);

    assertTrue(hidden(version, MEMBER));
    verify(trashService, never()).isInTrash(version);
  }

  @Test
  public void aVersionWhoseDocumentCannotBeFoundIsHiddenFromAnyoneButAnAdministrator() throws Exception {
    when(session.getNodeByUUID("document-uuid")).thenThrow(new ItemNotFoundException("gone"));

    assertUnresolvedVersion("the document is missing");
  }

  @Test
  public void aVersionWhoseDocumentTheUserCannotReadIsHiddenFromAnyoneButAnAdministrator() throws Exception {
    when(session.getNodeByUUID("document-uuid")).thenThrow(new AccessDeniedException("denied"));

    assertUnresolvedVersion("the document is not readable");
  }

  @Test
  public void aVersionWhoseDocumentFailsToBeLookedUpIsHiddenFromAnyoneButAnAdministrator() throws Exception {
    when(session.getNodeByUUID("document-uuid")).thenThrow(new RepositoryException("down"));

    assertUnresolvedVersion("the lookup fails");
  }

  @Test
  public void aVersionThatHoldsNoDocumentIdIsHiddenFromAnyoneButAnAdministrator() throws Exception {
    when(version.getProperty("jcr:frozenUuid")).thenThrow(new PathNotFoundException("no id"));

    assertUnresolvedVersion("the version holds no document id");
  }

  @Test
  public void aDocumentThatCannotBeTestedIsTakenForOneInTheTrash() throws Exception {
    when(trashService.isInTrash(document)).thenThrow(new RepositoryException("down"));

    assertTrue("a user", hidden(document, MEMBER));
    assertTrue("no identity", hidden(document, null));
    assertFalse("an administrator", hidden(document, ADMINISTRATOR));
  }

  @Test
  public void aNodeThatCannotBeToldFromAVersionIsTakenForADocumentInTheTrash() throws Exception {
    when(document.isNodeType("nt:frozenNode")).thenThrow(new RepositoryException("down"));

    assertTrue("a user", hidden(document, MEMBER));
    assertTrue("no identity", hidden(document, null));
    assertFalse("an administrator", hidden(document, ADMINISTRATOR));
    verify(trashService, never()).isInTrash(any());
  }

  @Test
  public void theDocumentOfAVersionThatCannotBeTestedIsTakenForOneInTheTrash() throws Exception {
    when(trashService.isInTrash(document)).thenThrow(new RepositoryException("down"));

    assertTrue("a user", hidden(version, MEMBER));
    assertTrue("no identity", hidden(version, null));
    assertFalse("an administrator", hidden(version, ADMINISTRATOR));
  }

  /** A version whose document is not resolved: hidden but from an administrator, the trash never asked. */
  private void assertUnresolvedVersion(String why) throws Exception {
    assertTrue(why + ", a user", hidden(version, MEMBER));
    assertTrue(why + ", no identity", hidden(version, null));
    assertFalse(why + ", an administrator", hidden(version, ADMINISTRATOR));
    verify(trashService, never()).isInTrash(any());
  }

  /** What the rule answers; a rule that throws instead of answering fails the test by assertion. */
  private boolean hidden(Node node, Identity identity) {
    try {
      return TrashedDocumentAccess.isHiddenInTrash(trashService, node, identity);
    } catch (RuntimeException e) {
      throw new AssertionError("the rule must answer, it threw " + e, e);
    }
  }
}
