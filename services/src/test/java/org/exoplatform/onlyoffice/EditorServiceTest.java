package org.exoplatform.onlyoffice;

import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

import javax.jcr.Node;
import javax.jcr.Session;
import javax.ws.rs.core.MultivaluedMap;
import javax.ws.rs.core.Response;
import javax.ws.rs.core.UriInfo;

import jakarta.servlet.http.HttpServletRequest;

import org.apache.commons.io.IOUtils;
import org.json.JSONObject;
import org.junit.Test;
import org.mockito.Mockito;

import org.exoplatform.container.ExoContainer;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.container.PortalContainer;
import org.exoplatform.container.component.RequestLifeCycle;
import org.exoplatform.onlyoffice.jpa.storage.cache.CachedEditorConfigStorage;
import org.exoplatform.onlyoffice.rest.EditorService;
import org.exoplatform.onlyoffice.test.AbstractResourceTest;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.ext.app.SessionProviderService;
import org.exoplatform.services.jcr.impl.core.NodeImpl;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.rest.impl.ContainerResponse;
import org.exoplatform.services.rest.impl.MultivaluedMapImpl;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

/**
 * The Class EditorServiceTest.
 */

public class EditorServiceTest extends AbstractResourceTest {

  /** The Constant LOG. */
  protected static final Log    LOG              = ExoLogger.getLogger(EditorServiceTest.class);

  /** The Constant RESOURCE_URL. */
  protected static final String RESOURCE_URL     = "/onlyoffice/editor";

  /** The Constant USER. */
  protected static final String USER             = "john";

  /** A user other than the test's. */
  protected static final String OTHER_USER       = "mary";

  /** The Constant SECRET_KEY. */
  protected static final String SECRET_KEY       = "1fRW5pBZu3UIBEdebbpDpKJ4hwExSQoSe97tw8gyYNhqnM1biHb";

  /** The Constant WRONG_SECRET_KEY. */
  protected static final String WRONG_SECRET_KEY = "WRONG-SECRET-KEY-94037466gKfv37jvfdG43";

  /** The key. */
  protected String              key;

  /** The id of the test document. */
  protected String              documentId;

  /** The content payload. */
  protected Map<String, Object> contentPayload   = new HashMap<>();

  /** The status payload. */
  protected Map<String, Object> statusPayload    = new HashMap<>();

  /** The status payload json. */
  protected String              statusPayloadJson;

  /**
   * Before class.
   */
  @Override
  protected void beforeClass() {
    super.beforeClass();
    if (key == null) {
      try {
        startSessionAs(USER);
        ExoContainer contextContainer = ExoContainerContext.getCurrentContainerIfPresent();
        String containerName = PortalContainer.getCurrentPortalContainerName();
        try {
          ExoContainer exoContainer = ExoContainerContext.getContainerByName(containerName);
          ExoContainerContext.setCurrentContainer(exoContainer);
          RequestLifeCycle.begin(exoContainer);
          LOG.info("Life cycle of {} container started.", containerName);
          key = createTestDocument(USER, "abc.docx", "Testing Content");
          documentId = testDocumentId;
          contentPayload.put("key", key);
          statusPayload.put("key", key);
          statusPayload.put("status", 1);
          statusPayload.put("url", "localhost");
          statusPayload.put("error", 0);
          statusPayloadJson = "{ \"key\": \"" + key + "\", \"status\": 1, \"url\": \"localhost\", \"error\": 0 }";
        } finally {
          RequestLifeCycle.end();
          ExoContainerContext.setCurrentContainer(contextContainer);
          LOG.info("Life cycle of {} container ended.", containerName);
        }
      } catch (Exception e) {
        LOG.error("Cannot prepare status payload", e);
      }
    }
  }

  /**
   * Test content.
   *
   * @throws Exception the exception
   */
  @Test
  public void testContent() throws Exception {
    String token = DocumentServerFixture.load(DocumentServerFixture.DOWNLOAD_DOCUMENT)
                                        .downloadToken("http://127.0.0.1:8080/rest" + RESOURCE_URL + "/content/" + USER + "/" + key,
                                                       SECRET_KEY);

    MultivaluedMap<String, String> headers = new MultivaluedMapImpl();
    headers.putSingle("authorization", "Bearer " + token);
    ContainerResponse response = service("GET", RESOURCE_URL + "/content/" + USER + "/" + key, "", headers, null);
    String content = IOUtils.toString((InputStream) response.getEntity(), StandardCharsets.UTF_8.name());

    assertNotNull(response);
    assertEquals(200, response.getStatus());
    assertEquals("Testing Content", content);
    assertEquals("private, no-store", response.getHttpHeaders().getFirst("Cache-Control"));
  }

  /**
   * The viewer configuration of a document is cached by no one, nor is any
   * answer refusing it, and a document the request may not view is answered as
   * not found, with no detail.
   *
   * @throws Exception the exception
   */
  @Test
  public void testViewerConfigIsNotCached() throws Exception {
    startSessionAs(USER);
    Node node = session.getRootNode().addNode("viewed.docx", "nt:file");
    Node contentNode = node.addNode("jcr:content", "nt:unstructured");
    contentNode.setProperty("jcr:mimeType", "application/vnd.oasis.opendocument.text");
    contentNode.setProperty("jcr:lastModified", Calendar.getInstance());
    contentNode.setProperty("jcr:data", "Viewed Content");
    session.save();
    String docId = onlyofficeEditorService.initDocument(node);
    String workspace = session.getWorkspace().getName();
    try {
      ContainerResponse viewer = service("GET", RESOURCE_URL + "/viewer/" + workspace + "/" + docId, "", null, null);
      ContainerResponse unknown = service("GET", RESOURCE_URL + "/viewer/" + workspace + "/unknown-document", "", null, null);
      ContainerResponse failed = service("GET", RESOURCE_URL + "/viewer/unknown-workspace/" + docId, "", null, null);

      assertEquals(500, failed.getStatus());
      assertTrue(((javax.ws.rs.core.CacheControl) failed.getHttpHeaders().getFirst("Cache-Control")).isPrivate()
          && ((javax.ws.rs.core.CacheControl) failed.getHttpHeaders().getFirst("Cache-Control")).isNoStore());
      assertEquals(200, viewer.getStatus());
      assertTrue(((javax.ws.rs.core.CacheControl) viewer.getHttpHeaders().getFirst("Cache-Control")).isPrivate()
          && ((javax.ws.rs.core.CacheControl) viewer.getHttpHeaders().getFirst("Cache-Control")).isNoStore());
      assertEquals(404, unknown.getStatus());
      assertEquals("{\"error\":\"Document not found\"}", unknown.getEntity());
      assertTrue(((javax.ws.rs.core.CacheControl) unknown.getHttpHeaders().getFirst("Cache-Control")).isPrivate()
          && ((javax.ws.rs.core.CacheControl) unknown.getHttpHeaders().getFirst("Cache-Control")).isNoStore());
    } finally {
      node.remove();
      session.save();
    }
  }

  /**
   * The Document Server's fetch of the content of a document its user may no
   * longer view is answered as not found, with no detail.
   *
   * @throws Exception the exception
   */
  @Test
  public void testContentOfARemovedDocumentIsNotFound() throws Exception {
    startSessionAs(USER);
    String removedKey = createTestDocument(USER, "removed.docx", "Removed Content");
    session.getRootNode().getNode("removed.docx").remove();
    session.save();
    String token = Jwts.builder()
                       .setSubject("exo-onlyoffice")
                       .expiration(inFiveMinutes())
                       .claim("payload", Map.of("key", removedKey))
                       .claim("operation", "download")
                       .signWith(Keys.hmacShaKeyFor(SECRET_KEY.getBytes()))
                       .compact();

    MultivaluedMap<String, String> headers = new MultivaluedMapImpl();
    headers.putSingle("authorization", "Bearer " + token);
    ContainerResponse response = service("GET", RESOURCE_URL + "/content/" + USER + "/" + removedKey, "", headers, null);

    assertEquals(404, response.getStatus());
    assertEquals("{\"error\":\"Document not found\"}", response.getEntity());
    assertEquals("private, no-store", response.getHttpHeaders().getFirst("Cache-Control"));
  }

  /**
   * The Document Server's fetch of the content of a document its user may no
   * longer read is answered as not found, with no detail.
   *
   * @throws Exception the exception
   */
  @Test
  public void testContentOfADocumentItsUserMayNoLongerReadIsNotFound() throws Exception {
    startSessionAs(USER);
    String withdrawnKey = createTestDocument(USER, "withdrawn.docx", "Withdrawn Content");
    Session systemSession = systemSession("portal-test");
    NodeImpl node = (NodeImpl) systemSession.getRootNode().getNode("withdrawn.docx");
    node.addMixin("exo:privilegeable");
    systemSession.save();
    node.setPermissions(Map.of(OTHER_USER, PermissionType.ALL));
    node.save();
    String token = Jwts.builder()
                       .setSubject("exo-onlyoffice")
                       .expiration(inFiveMinutes())
                       .claim("payload", Map.of("key", withdrawnKey))
                       .claim("operation", "download")
                       .signWith(Keys.hmacShaKeyFor(SECRET_KEY.getBytes()))
                       .compact();
    MultivaluedMap<String, String> headers = new MultivaluedMapImpl();
    headers.putSingle("authorization", "Bearer " + token);
    try {
      ContainerResponse response = service("GET", RESOURCE_URL + "/content/" + USER + "/" + withdrawnKey, "", headers, null);

      assertEquals(404, response.getStatus());
      assertEquals("{\"error\":\"Document not found\"}", response.getEntity());
      assertEquals("private, no-store", response.getHttpHeaders().getFirst("Cache-Control"));
    } finally {
      removeAsSystem(node);
    }
  }

  /**
   * The viewer configuration of a document the request may not read is
   * answered as not found, with nothing of the document in the answer.
   *
   * @throws Exception the exception
   */
  @Test
  public void testViewerConfigOfADocumentTheRequestMayNotReadIsNotFound() throws Exception {
    startSessionAs(USER);
    NodeImpl node = createDocumentAsSystem("portal-test", "", "unreadable.docx", Map.of(OTHER_USER, PermissionType.ALL));
    try {
      ContainerResponse response = service("GET", RESOURCE_URL + "/viewer/portal-test/" + node.getUUID(), "", null, null);

      assertEquals(404, response.getStatus());
      assertEquals("{\"error\":\"Document not found\"}", response.getEntity());
      assertTrue(((javax.ws.rs.core.CacheControl) response.getHttpHeaders().getFirst("Cache-Control")).isPrivate()
          && ((javax.ws.rs.core.CacheControl) response.getHttpHeaders().getFirst("Cache-Control")).isNoStore());
    } finally {
      removeAsSystem(node);
    }
  }

  /**
   * The editor configuration of a document in the trash is answered as not
   * found, whoever may write it.
   *
   * @throws Exception the exception
   */
  @Test
  public void testEditorConfigOfADocumentInTheTrashIsNotFound() throws Exception {
    startSessionAs(USER);
    NodeImpl node = createDocumentAsSystem("collaboration", "Trash/bin", "edited.docx", Map.of(USER, PermissionType.ALL));
    // Called directly: the test's request handler checks no role, and this
    // resource method is for users only
    EditorService editorResource = getContainer().getComponentInstanceOfType(EditorService.class);
    UriInfo uriInfo = Mockito.mock(UriInfo.class);
    Mockito.when(uriInfo.getRequestUri())
           .thenReturn(new URI("http://localhost:8080/portal/rest" + RESOURCE_URL + "/config/collaboration/Trash/bin/edited.docx"));
    try {
      Response response = editorResource.configPost(uriInfo,
                                                    Mockito.mock(HttpServletRequest.class),
                                                    "collaboration",
                                                    "Trash/bin/edited.docx");

      assertEquals(404, response.getStatus());
      assertEquals("{\"error\":\"Document not found\"}", response.getEntity());
    } finally {
      removeAsSystem(node);
    }
  }

  private Session systemSession(String workspace) throws Exception {
    return SessionProviderService.getSystemSessionProvider().getSession(workspace, SessionProviderService.getRepository());
  }

  /**
   * A document created in a system session under a folder of a workspace,
   * whose own permissions are the only ones.
   */
  private NodeImpl createDocumentAsSystem(String workspace,
                                          String folderPath,
                                          String title,
                                          Map<String, String[]> permissions) throws Exception {
    Session systemSession = systemSession(workspace);
    Node folder = systemSession.getRootNode();
    for (String segment : folderPath.split("/")) {
      if (!segment.isEmpty()) {
        folder = folder.hasNode(segment) ? folder.getNode(segment) : folder.addNode(segment, "nt:folder");
      }
    }
    NodeImpl node = (NodeImpl) folder.addNode(title, "nt:file");
    node.addMixin("exo:privilegeable");
    node.addMixin("mix:referenceable");
    Node contentNode = node.addNode("jcr:content", "nt:unstructured");
    contentNode.setProperty("jcr:mimeType", "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    contentNode.setProperty("jcr:lastModified", Calendar.getInstance());
    contentNode.setProperty("jcr:data", "Content");
    systemSession.save();
    node.setPermissions(permissions);
    node.save();
    return node;
  }

  private void removeAsSystem(NodeImpl node) throws Exception {
    Session systemSession = systemSession(node.getSession().getWorkspace().getName());
    systemSession.getNodeByUUID(node.getUUID()).remove();
    systemSession.save();
  }

  /**
   * Test content wrong token.
   *
   * @throws Exception the exception
   */
  @Test
  public void testContentWrongToken() throws Exception {
    String token = Jwts.builder()
                       .setSubject("exo-onlyoffice")
                       .expiration(inFiveMinutes())
                       .claim("payload", contentPayload)
                       .claim("operation", "download")
                       .signWith(Keys.hmacShaKeyFor(WRONG_SECRET_KEY.getBytes()))
                       .compact();

    MultivaluedMap<String, String> headers = new MultivaluedMapImpl();
    headers.putSingle("authorization", "Bearer " + token);
    ContainerResponse response = service("GET", RESOURCE_URL + "/content/" + USER + "/" + key, "", headers, null);

    assertNotNull(response);
    assertEquals(401, response.getStatus());
    assertEquals("{\"error\":\"The token is not valid\"}", response.getEntity());
    assertEquals("private, no-store", response.getHttpHeaders().getFirst("Cache-Control"));
  }

  /**
   * Test content no token.
   *
   * @throws Exception the exception
   */
  @Test
  public void testContentNoToken() throws Exception {
    ContainerResponse response = service("GET", RESOURCE_URL + "/content/" + USER + "/" + key, "", null, null);

    assertNotNull(response);
    assertEquals(401, response.getStatus());
    assertEquals("{\"error\":\"The token is not valid\"}", response.getEntity());
  }

  /**
   * The token the Document Server signed to fetch another user's content URL
   * is refused at this user's content URL.
   *
   * @throws Exception the exception
   */
  @Test
  public void testContentRefusesATokenSignedForAnotherUsersPath() throws Exception {
    String token = DocumentServerFixture.load(DocumentServerFixture.DOWNLOAD_DOCUMENT)
                                        .downloadToken("http://127.0.0.1:8080/rest" + RESOURCE_URL + "/content/mary/" + key,
                                                       SECRET_KEY);

    assertContentRefused(token);
  }

  /**
   * A token signed for a URL that merely ends with the document's key, a URL
   * of another endpoint, or of no endpoint of the addon, is refused.
   *
   * @throws Exception the exception
   */
  @Test
  public void testContentRefusesATokenSignedForAnotherPathEndingWithTheKey() throws Exception {
    for (String url : new String[] { "http://attacker.example.org/images/" + key, //
        "http://attacker.example.org/images/logo-" + key, //
        "http://127.0.0.1:8080/rest" + RESOURCE_URL + "/status/" + USER + "/" + key, //
        "http://127.0.0.1:8080/rest" + RESOURCE_URL + "/content/" + USER + "/logo-" + key, //
        "http://127.0.0.1:8080/rest" + RESOURCE_URL + "/content/" + key }) {
      assertContentRefused(DocumentServerFixture.load(DocumentServerFixture.DOWNLOAD_DOCUMENT).downloadToken(url, SECRET_KEY));
    }
  }

  /**
   * The token of this user's content URL opens it on whatever host and under
   * whatever context the Document Server fetched it: the editor's URLs carry
   * the portal container before the REST context, the Document Builder's do
   * not, a reverse proxy or an internal address changes the host, and a query
   * adds to the path nothing the check reads.
   *
   * @throws Exception the exception
   */
  @Test
  public void testContentAcceptsTheTokenOfItsOwnPathOnAnyHostAndContext() throws Exception {
    for (String url : new String[] { "http://127.0.0.1:8080/portal/rest" + RESOURCE_URL + "/content/" + USER + "/" + key, //
        "https://exo.example.org/rest" + RESOURCE_URL + "/content/" + USER + "/" + key, //
        "http://10.0.0.12:8080/rest" + RESOURCE_URL + "/content/" + USER + "/" + key + "?x=1" }) {
      MultivaluedMap<String, String> headers = new MultivaluedMapImpl();
      headers.putSingle("authorization",
                        "Bearer " + DocumentServerFixture.load(DocumentServerFixture.DOWNLOAD_DOCUMENT).downloadToken(url, SECRET_KEY));
      ContainerResponse response = service("GET", RESOURCE_URL + "/content/" + USER + "/" + key, "", headers, null);

      assertNotNull(response);
      assertEquals(url, 200, response.getStatus());
    }
  }

  /**
   * The content is served only for the document key the token was issued for:
   * a request whose key segment is another key than the configuration's
   * document key, with a token valid for that very path, gets no content.
   *
   * @throws Exception the exception
   */
  @Test
  public void testContentIsServedOnlyForTheDocumentKey() throws Exception {
    assertNotNull(documentId);
    CachedEditorConfigStorage configs = ((OnlyofficeEditorServiceImpl) onlyofficeEditorService).cachedEditorConfigStorage;
    configs.getConfigsByDocId(documentId);
    assertNotNull(configs.getConfigsByKey(documentId));
    assertNotNull(configs.getConfigsByKey(documentId).get(USER));
    String url = "http://127.0.0.1:8080/rest" + RESOURCE_URL + "/content/" + USER + "/" + documentId;
    MultivaluedMap<String, String> headers = new MultivaluedMapImpl();
    headers.putSingle("authorization",
                      "Bearer " + DocumentServerFixture.load(DocumentServerFixture.DOWNLOAD_DOCUMENT).downloadToken(url, SECRET_KEY));

    ContainerResponse response = service("GET", RESOURCE_URL + "/content/" + USER + "/" + documentId, "", headers, null);

    assertNotNull(response);
    assertEquals(400, response.getStatus());
    assertEquals("{\"error\":\"File key not found " + documentId + "\"}", response.getEntity());
  }

  private void assertContentRefused(String token) throws Exception {
    MultivaluedMap<String, String> headers = new MultivaluedMapImpl();
    headers.putSingle("authorization", "Bearer " + token);
    ContainerResponse response = service("GET", RESOURCE_URL + "/content/" + USER + "/" + key, "", headers, null);

    assertNotNull(response);
    assertEquals(401, response.getStatus());
    assertEquals("{\"error\":\"The token is not valid\"}", response.getEntity());
  }

  /**
   * Test status.
   *
   * @throws Exception the exception
   */
  @Test
  public void testStatus() throws Exception {
    DocumentServerFixture callback = DocumentServerFixture.load(DocumentServerFixture.CALLBACK_EDITING);

    String token = callback.callbackToken(key, USER, SECRET_KEY);
    String body = callback.callbackBodyAsSent(key, USER, SECRET_KEY);

    MultivaluedMap<String, String> headers = new MultivaluedMapImpl();
    headers.putSingle("authorization", "Bearer " + token);
    ContainerResponse response = service("POST",
                                         RESOURCE_URL + "/status/" + USER + "/" + key,
                                         "",
                                         headers,
                                         body.getBytes(StandardCharsets.UTF_8));

    assertNotNull(response);
    assertEquals(200, response.getStatus());
    assertEquals("{\"error\": 0}", response.getEntity());
  }

  /**
   * Test status wrong token.
   *
   * @throws Exception the exception
   */
  @Test
  public void testStatusWrongToken() throws Exception {
    String token = Jwts.builder()
                       .setSubject("exo-onlyoffice")
                       .expiration(inFiveMinutes())
                       .claim("payload", statusPayload)
                       .claim("operation", "callback")
                       .signWith(Keys.hmacShaKeyFor(WRONG_SECRET_KEY.getBytes()))
                       .compact();

    MultivaluedMap<String, String> headers = new MultivaluedMapImpl();
    headers.putSingle("authorization", "Bearer " + token);
    ContainerResponse response = service("POST",
                                         RESOURCE_URL + "/status/" + USER + "/" + key,
                                         "",
                                         headers,
                                         statusPayloadJson.getBytes());
    assertNotNull(response);
    assertEquals(401, response.getStatus());
    assertEquals("{\"error\":\"The token is not valid\"}", response.getEntity());
  }

  /**
   * Test status no token.
   *
   * @throws Exception the exception
   */
  @Test
  public void testStatusNoToken() throws Exception {
    ContainerResponse response = service("POST",
                                         RESOURCE_URL + "/status/" + USER + "/" + key,
                                         "",
                                         null,
                                         statusPayloadJson.getBytes());
    assertNotNull(response);
    assertEquals(401, response.getStatus());
    assertEquals("{\"error\":\"The token is not valid\"}", response.getEntity());
  }

  /**
   * A save callback token is not a download token: the content endpoint
   * refuses it although it is signed, unexpired and names the document's key.
   *
   * @throws Exception the exception
   */
  @Test
  public void testContentRefusesACallbackToken() throws Exception {
    String token = Jwts.builder()
                       .setSubject("exo-onlyoffice")
                       .expiration(inFiveMinutes())
                       .claim("payload", contentPayload)
                       .claim("operation", "callback")
                       .signWith(Keys.hmacShaKeyFor(SECRET_KEY.getBytes()))
                       .compact();

    MultivaluedMap<String, String> headers = new MultivaluedMapImpl();
    headers.putSingle("authorization", "Bearer " + token);
    ContainerResponse response = service("GET", RESOURCE_URL + "/content/" + USER + "/" + key, "", headers, null);

    assertNotNull(response);
    assertEquals(401, response.getStatus());
    assertEquals("{\"error\":\"The token is not valid\"}", response.getEntity());
  }

  /**
   * A download token cannot trigger a save: the status endpoint refuses it
   * although it is signed, unexpired and names the document's key.
   *
   * @throws Exception the exception
   */
  @Test
  public void testStatusRefusesADownloadToken() throws Exception {
    String token = Jwts.builder()
                       .setSubject("exo-onlyoffice")
                       .expiration(inFiveMinutes())
                       .claim("payload", statusPayload)
                       .claim("operation", "download")
                       .signWith(Keys.hmacShaKeyFor(SECRET_KEY.getBytes()))
                       .compact();

    assertStatusRefused(token);
  }

  /**
   * A token without a purpose, as ONLYOFFICE Docs 9.x signed its callbacks, is
   * refused although it is signed and unexpired.
   *
   * @throws Exception the exception
   */
  @Test
  public void testStatusRefusesATokenWithoutPurpose() throws Exception {
    String token = Jwts.builder()
                       .setSubject("exo-onlyoffice")
                       .expiration(inFiveMinutes())
                       .claim("payload", statusPayload)
                       .signWith(Keys.hmacShaKeyFor(SECRET_KEY.getBytes()))
                       .compact();

    assertStatusRefused(token);
  }

  /**
   * The save callbacks ONLYOFFICE Docs 10.0 sent (status 6, force-save; status
   * 2, closed after a change), posted as sent, pass the token and body check
   * of the status endpoint and reach the document update, which finds their
   * editor and user. Their saved file is not reachable from the test: the
   * download, which logs its failure, is not asserted.
   *
   * @throws Exception the exception
   */
  @Test
  public void testStatusAcceptsTheCapturedSaves() throws Exception {
    for (String fixture : new String[] { DocumentServerFixture.CALLBACK_FORCESAVED, DocumentServerFixture.CALLBACK_SAVED }) {
      DocumentServerFixture callback = DocumentServerFixture.load(fixture);
      MultivaluedMap<String, String> headers = new MultivaluedMapImpl();
      headers.putSingle("authorization", "Bearer " + callback.callbackToken(key, USER, SECRET_KEY));
      ContainerResponse response = service("POST",
                                           RESOURCE_URL + "/status/" + USER + "/" + key,
                                           "",
                                           headers,
                                           callback.callbackBodyAsSent(key, USER, SECRET_KEY).getBytes(StandardCharsets.UTF_8));

      assertNotNull(response);
      assertEquals(fixture, 200, response.getStatus());
      assertEquals(fixture, "{\"error\": 0}", response.getEntity());
    }
  }

  /**
   * A valid callback token for this document does not let its holder post
   * another callback: a body that is not the signed payload is refused.
   *
   * @throws Exception the exception
   */
  @Test
  public void testStatusRefusesABodyOtherThanTheSignedOne() throws Exception {
    DocumentServerFixture callback = DocumentServerFixture.load(DocumentServerFixture.CALLBACK_EDITING);
    String token = callback.callbackToken(key, USER, SECRET_KEY);
    String otherKey = new JSONObject(callback.callbackBody(key, USER)).put("key", "another-document-key").toString();
    String otherUrl = new JSONObject(callback.callbackBody(key, USER))
                                                                               .put("status", 2)
                                                                               .put("url", "http://127.0.0.1:1/other.docx")
                                                                               .toString();

    for (String body : new String[] { otherKey, otherUrl }) {
      MultivaluedMap<String, String> headers = new MultivaluedMapImpl();
      headers.putSingle("authorization", "Bearer " + token);
      ContainerResponse response = service("POST",
                                           RESOURCE_URL + "/status/" + USER + "/" + key,
                                           "",
                                           headers,
                                           body.getBytes(StandardCharsets.UTF_8));
      assertNotNull(response);
      assertEquals(body, 401, response.getStatus());
      assertEquals("{\"error\":\"The token is not valid\"}", response.getEntity());
    }
  }

  /**
   * @return an expiry five minutes ahead, as ONLYOFFICE Docs 10.0 sets it
   *         ({@code iat} + 300 s), so that a refusal is not caused by a missing or
   *         past expiry
   */
  private static Date inFiveMinutes() {
    return new Date(System.currentTimeMillis() + 300_000);
  }

  private void assertStatusRefused(String token) throws Exception {
    MultivaluedMap<String, String> headers = new MultivaluedMapImpl();
    headers.putSingle("authorization", "Bearer " + token);
    ContainerResponse response = service("POST",
                                         RESOURCE_URL + "/status/" + USER + "/" + key,
                                         "",
                                         headers,
                                         statusPayloadJson.getBytes());
    assertNotNull(response);
    assertEquals(401, response.getStatus());
    assertEquals("{\"error\":\"The token is not valid\"}", response.getEntity());
  }

}
