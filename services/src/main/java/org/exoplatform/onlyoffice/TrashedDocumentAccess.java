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

import javax.jcr.Node;
import javax.jcr.RepositoryException;

import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.MembershipEntry;

/**
 * The rule by which a document in the trash is read by the platform
 * administrators only, until it is restored.
 */
public final class TrashedDocumentAccess {

  private static final Log             LOG                     = ExoLogger.getLogger(TrashedDocumentAccess.class);

  private static final MembershipEntry PLATFORM_ADMINISTRATORS = MembershipEntry.parse("*:/platform/administrators");

  private static final String          NT_FROZEN_NODE          = "nt:frozenNode";

  private static final String          JCR_FROZEN_UUID         = "jcr:frozenUuid";

  private TrashedDocumentAccess() {
    // static helper
  }

  /**
   * Tells whether a node is out of the reach of an identity because it is in the
   * trash. A missing identity is not an administrator. A node that cannot be
   * tested is taken for one in the trash, and is therefore hidden from anyone
   * but an administrator: the failure is logged and never reaches the caller,
   * so that such a node is answered as a missing one. A version (a frozen node,
   * which lives under the version storage and not under the trash) is tested on
   * the node it versions, and is hidden from anyone but an administrator when
   * that node cannot be found or read.
   *
   * @param trashService the trash service
   * @param node the node
   * @param identity the identity that asks for the node
   * @return true when the node, or the node it versions, is in the trash or
   *         cannot be tested, or when the node it versions cannot be found, and
   *         the identity is not a platform administrator
   */
  public static boolean isHiddenInTrash(TrashService trashService, Node node, Identity identity) {
    boolean administrator = identity != null && identity.isMemberOf(PLATFORM_ADMINISTRATORS);
    return isInTrashOrUnresolved(trashService, node) && !administrator;
  }

  /**
   * @param node a node
   * @return true when the node is a version of a document (a frozen node)
   * @throws RepositoryException when the node type cannot be read
   */
  static boolean isVersion(Node node) throws RepositoryException {
    return node.isNodeType(NT_FROZEN_NODE);
  }

  /**
   * @param version a version of a document (a frozen node)
   * @return the id of the document the version versions
   * @throws RepositoryException when the version holds no document id
   */
  static String versionedId(Node version) throws RepositoryException {
    return version.getProperty(JCR_FROZEN_UUID).getString();
  }

  /**
   * @param version a version of a document (a frozen node)
   * @return the document the version versions, read in the session of the
   *         version
   * @throws RepositoryException when that document cannot be found or read
   */
  static Node versionedNode(Node version) throws RepositoryException {
    return version.getSession().getNodeByUUID(versionedId(version));
  }

  private static boolean isInTrashOrUnresolved(TrashService trashService, Node node) {
    try {
      if (!isVersion(node)) {
        return trashService.isInTrash(node);
      }
      Node versioned;
      try {
        versioned = versionedNode(node);
      } catch (RepositoryException e) {
        // the node the version belongs to cannot be found or read: the version is given to an administrator only
        LOG.debug("The node a version belongs to cannot be found, the version is not given", e);
        return true;
      }
      return trashService.isInTrash(versioned);
    } catch (RepositoryException e) {
      LOG.warn("Cannot tell whether a document is in the trash, it is not given", e);
      return true;
    }
  }
}
