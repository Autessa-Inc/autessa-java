/*
 * Copyright 2026 Autessa, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.autessa.cdk.deploy;

import com.autessa.core.AutessaClient;
import com.autessa.core.Waiter;
import com.autessa.core.http.ApiRequest;
import com.autessa.core.http.Multipart;
import com.autessa.core.http.RequestOptions;
import com.autessa.core.pagination.Pagination;
import com.autessa.core.pagination.Paginator;
import com.autessa.generated.model.DeploymentResponse;
import com.autessa.generated.model.ExportResponseDraft;
import com.autessa.generated.model.FilesResponse;
import com.autessa.generated.model.PreviewResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The deploy API, with a deploy key. Most people use the Maven or Gradle plugin (or {@link
 * AutessaCommands}) instead of calling this directly.
 */
public final class DeployClient {

  /** Deployment states that will not change any more. */
  public static final Set<DeploymentResponse.StatusEnum> FINISHED =
      EnumSet.of(DeploymentResponse.StatusEnum.SUCCEEDED, DeploymentResponse.StatusEnum.FAILED, DeploymentResponse.StatusEnum.ROLLED_BACK);

  private final AutessaClient client;
  private final HttpClient downloads = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build();

  private final Map<String, String> sourceHeaders;
  private final String tenant;

  /**
   * Names the tenant a request means to change. The server refuses the request, before changing anything, when the
   * deploy key belongs to a different tenant.
   */
  public static final String TENANT_HEADER = "X-Autessa-Tenant";

  /**
   * A client whose deploys say where they come from by the environment: {@code GITHUB_ACTION} in a GitHub
   * Actions run, else {@code CLI}.
   *
   * @param client a client whose key is a deploy key for the target tenant
   */
  public DeployClient(AutessaClient client) {
    this(client, DeploySource.headers(null, System::getenv));
  }

  /** Same, naming the source: a program calling this directly may say {@link DeploySource#API}. */
  public DeployClient(AutessaClient client, DeploySource source) {
    this(client, DeploySource.headers(source, System::getenv));
  }

  /** Same, with the source headers built by {@link DeploySource#headers}. */
  public DeployClient(AutessaClient client, Map<String, String> sourceHeaders) {
    this(client, sourceHeaders, null);
  }

  /**
   * Same, naming on every request the tenant the key is meant for, so a key for another tenant is refused instead of
   * changing that tenant.
   *
   * @param tenant the tenant id as Settings shows it, or {@code null} to let the key alone decide
   */
  public DeployClient(AutessaClient client, Map<String, String> sourceHeaders, String tenant) {
    this.client = Objects.requireNonNull(client, "client").forFeature("deploy");
    this.sourceHeaders = Map.copyOf(Objects.requireNonNull(sourceHeaders, "sourceHeaders"));
    this.tenant = tenant == null || tenant.isBlank() ? null : tenant;
  }

  private RequestOptions.Builder withSource(RequestOptions.Builder b) {
    sourceHeaders.forEach(b::header);
    return named(b);
  }

  private RequestOptions.Builder named(RequestOptions.Builder b) {
    return tenant == null ? b : b.header(TENANT_HEADER, tenant);
  }

  private ApiRequest named(ApiRequest.Builder b) {
    return b.options(named(RequestOptions.builder()).build()).build();
  }

  /** The Manifest v2 JSON Schema the server uses. */
  public JsonNode schema() {
    JsonNode r = client.execute(named(ApiRequest.get("/clients/deploy/schema")), JsonNode.class);
    // The server wraps it as {schema: {...}}; a bare schema is accepted too.
    return r != null && r.path("schema").isObject() ? r.get("schema") : r;
  }

  /** Which of these file hashes the server does not have yet. */
  public List<String> missingFiles(List<String> hashes) {
    if (hashes.isEmpty()) {
      return List.of();
    }
    JsonNode r =
        client.execute(
            named(ApiRequest.get("/clients/deploy/files/missing").query("hashes", String.join(",", hashes))),
            JsonNode.class);
    // {missing: [...]} lists the ones still to upload (older servers call it {hashes: [...]}).
    JsonNode list = r == null ? null : r.has("missing") ? r.get("missing") : r.get("hashes");
    List<String> out = new java.util.ArrayList<>();
    if (list != null && list.isArray()) {
      list.forEach(h -> out.add(h.asText()));
    }
    return out;
  }

  /** Uploads files, one part per file named by its {@code sha256:<hex>} hash. */
  public List<String> uploadFiles(Map<String, byte[]> filesByHash) {
    if (filesByHash.isEmpty()) {
      return List.of();
    }
    Multipart mp = Multipart.create();
    filesByHash.forEach((hash, bytes) -> mp.file(hash, hash.replace(':', '-'), "application/octet-stream", bytes));
    FilesResponse r =
        client.execute(named(ApiRequest.post("/clients/deploy/files").multipart(mp)), FilesResponse.class);
    return r.getHashes() == null ? List.of() : r.getHashes();
  }

  /** A server-side preview of what deploying this manifest would change. Nothing is changed. */
  public PreviewResponse preview(JsonNode manifest, String stage, boolean prune) {
    return preview(manifest, stage, prune, null, null);
  }

  /**
   * A preview that also sends the stage's variables and what to do about permission drift.
   *
   * @param variables the stage's variable values, or {@code null}
   * @param permissionDrift {@code REPORT} (list permissions changed outside the project) or {@code
   *     RESET} (put them back), case-insensitive; {@code null} for the server default
   */
  public PreviewResponse preview(
      JsonNode manifest, String stage, boolean prune, Map<String, ?> variables, String permissionDrift) {
    return preview(manifest, stage, prune, variables, permissionDrift, null);
  }

  /**
   * Same, with the stage's {@code allowPhonePurchase}: when true the server may buy a phone number for a
   * PhoneNumber no company number meets; the change is marked {@code costBearing} ({@code WILL PURCHASE}).
   * {@code null} leaves it out (the server default, false).
   */
  public PreviewResponse preview(
      JsonNode manifest,
      String stage,
      boolean prune,
      Map<String, ?> variables,
      String permissionDrift,
      Boolean allowPhonePurchase) {
    return preview(manifest, stage, prune, variables, permissionDrift, allowPhonePurchase, false, false);
  }

  /**
   * Same, with {@code adopt} and {@code allowDestructive}. A preview shows what they would allow either way:
   * the changes are marked {@code adopted} and {@code destructive}.
   */
  public PreviewResponse preview(
      JsonNode manifest,
      String stage,
      boolean prune,
      Map<String, ?> variables,
      String permissionDrift,
      Boolean allowPhonePurchase,
      boolean adopt,
      boolean allowDestructive) {
    ObjectNode body = body(manifest, stage, prune, variables, permissionDrift, allowPhonePurchase, adopt, allowDestructive);
    return previewResponse(client.execute(named(ApiRequest.post("/clients/deploy/preview").json(body)), JsonNode.class));
  }

  /**
   * A preview of a manifest uploaded earlier as a file ({@link #uploadFiles}), named by its {@code sha256:<hex>}
   * hash. Use it when the manifest is too large to send inline.
   */
  public PreviewResponse previewUploaded(
      String manifestHash, String stage, boolean prune, Map<String, ?> variables, String permissionDrift) {
    return previewUploaded(manifestHash, stage, prune, variables, permissionDrift, null);
  }

  /** Same, with the stage's {@code allowPhonePurchase} ({@code null} leaves it out). */
  public PreviewResponse previewUploaded(
      String manifestHash,
      String stage,
      boolean prune,
      Map<String, ?> variables,
      String permissionDrift,
      Boolean allowPhonePurchase) {
    return previewUploaded(manifestHash, stage, prune, variables, permissionDrift, allowPhonePurchase, false, false);
  }

  /** Same, with {@code adopt} and {@code allowDestructive}. */
  public PreviewResponse previewUploaded(
      String manifestHash,
      String stage,
      boolean prune,
      Map<String, ?> variables,
      String permissionDrift,
      Boolean allowPhonePurchase,
      boolean adopt,
      boolean allowDestructive) {
    ObjectNode body = body(null, stage, prune, variables, permissionDrift, allowPhonePurchase, adopt, allowDestructive);
    body.put("manifestHash", manifestHash);
    return previewResponse(client.execute(named(ApiRequest.post("/clients/deploy/preview").json(body)), JsonNode.class));
  }

  /** {@code sha256:<hex>} of the manifest's JSON bytes, as {@link #manifestBytes} sends them. */
  public static String manifestHash(byte[] manifestJson) {
    try {
      return "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(manifestJson));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  /** The manifest as the UTF-8 JSON bytes that are uploaded and hashed. */
  public static byte[] manifestBytes(JsonNode manifest) {
    return manifest.toString().getBytes(StandardCharsets.UTF_8);
  }

  private PreviewResponse previewResponse(JsonNode r) {
    return client.convert(normalizePermissions(r), PreviewResponse.class);
  }

  /**
   * Permission changes are {@code {subject, before, after, widens}} with levels as strings. An older shape sent
   * {@code before}/{@code after} as {@code {principal, level}} objects; it is read into the same form.
   */
  public static JsonNode normalizePermissions(JsonNode r) {
    if (r == null || !r.path("changes").isArray()) {
      return r;
    }
    for (JsonNode ch : r.get("changes")) {
      if (!(ch.get("permission") instanceof ObjectNode p)) {
        continue;
      }
      JsonNode before = p.get("before");
      JsonNode after = p.get("after");
      if ((before == null || !before.isObject()) && (after == null || !after.isObject())) {
        continue;
      }
      if (!p.hasNonNull("subject")) {
        JsonNode principal = after != null && after.isObject() ? after.get("principal") : before.get("principal");
        if (principal != null && !principal.isNull()) {
          p.put("subject", principal.isTextual() ? principal.asText() : subject(principal));
        }
      }
      if (!p.has("widens") && widensByLists(before, after, ch.path("action").asText())) {
        p.put("widens", true);
      }
      p.set("before", level(before));
      p.set("after", level(after));
    }
    return r;
  }

  private static final List<String> LIST_KEYS = List.of("permissions", "operations", "roles", "grants");

  /** Without the server's widens: something in a list on the after side (a role's permissions, ...) that was not before. */
  private static boolean widensByLists(JsonNode before, JsonNode after, String action) {
    if ("DELETE".equals(action) || after == null || !after.isObject()) {
      return false;
    }
    for (String key : LIST_KEYS) {
      JsonNode a = after.get(key);
      if (a == null || !a.isArray()) {
        continue;
      }
      java.util.Set<String> had = new java.util.HashSet<>();
      if (before != null && before.path(key).isArray()) {
        before.get(key).forEach(x -> had.add(x.asText()));
      }
      for (JsonNode x : a) {
        if (!had.contains(x.asText())) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * One side as text: its {@code level}, else its lists ({@code permissions A, B}), else its JSON with sorted keys,
   * so a side left as it is reads the same before and after.
   */
  private static JsonNode level(JsonNode side) {
    if (side == null || !side.isObject()) {
      return side;
    }
    JsonNode l = side.get("level");
    if (l != null) {
      return l;
    }
    if (side.isEmpty()) {
      return com.fasterxml.jackson.databind.node.NullNode.getInstance();
    }
    List<String> parts = new java.util.ArrayList<>();
    for (String key : LIST_KEYS) {
      JsonNode list = side.get(key);
      if (list != null && list.isArray()) {
        List<String> items = new java.util.ArrayList<>();
        list.forEach(x -> items.add(x.asText()));
        java.util.Collections.sort(items);
        parts.add(key + " " + (items.isEmpty() ? "none" : String.join(", ", items)));
      }
    }
    if (parts.isEmpty() || parts.size() < side.size() - (side.has("principal") ? 1 : 0)) {
      return com.fasterxml.jackson.databind.node.TextNode.valueOf(stable(side));
    }
    return com.fasterxml.jackson.databind.node.TextNode.valueOf(String.join("; ", parts));
  }

  private static String stable(JsonNode n) {
    if (n.isObject()) {
      List<String> keys = new java.util.ArrayList<>();
      n.fieldNames().forEachRemaining(keys::add);
      java.util.Collections.sort(keys);
      StringBuilder sb = new StringBuilder("{");
      for (String k : keys) {
        if (sb.length() > 1) {
          sb.append(',');
        }
        sb.append('"').append(k).append("\":").append(stable(n.get(k)));
      }
      return sb.append('}').toString();
    }
    if (n.isArray()) {
      List<String> items = new java.util.ArrayList<>();
      n.forEach(x -> items.add(stable(x)));
      return "[" + String.join(",", items) + "]";
    }
    return n.toString();
  }

  private static String subject(JsonNode principal) {
    String type = principal.path("type").asText("");
    String name = principal.hasNonNull("email") ? principal.get("email").asText() : principal.path("name").asText("");
    return name.isEmpty() ? type : type.isEmpty() ? name : type + ":" + name;
  }

  private ObjectNode body(
      JsonNode manifest,
      String stage,
      boolean prune,
      Map<String, ?> variables,
      String permissionDrift,
      Boolean allowPhonePurchase,
      boolean adopt,
      boolean allowDestructive) {
    ObjectNode body = client.json().createObjectNode();
    if (manifest != null) {
      body.set("manifest", manifest);
    }
    body.put("stage", stage);
    body.put("prune", prune);
    if (variables != null && !variables.isEmpty()) {
      ObjectNode v = body.putObject("variables");
      variables.forEach((k, val) -> v.put(k, val == null ? null : String.valueOf(val)));
    }
    String drift = driftMode(permissionDrift);
    if (drift != null) {
      body.put("permissionDrift", drift);
    }
    if (allowPhonePurchase != null) {
      body.put("allowPhonePurchase", allowPhonePurchase);
    }
    if (adopt) {
      body.put("adopt", true);
    }
    if (allowDestructive) {
      body.put("allowDestructive", true);
    }
    return body;
  }

  /** {@code report} or {@code reset} (any case) as the wire value, or {@code null}. */
  static String driftMode(String permissionDrift) {
    if (permissionDrift == null || permissionDrift.isBlank()) {
      return null;
    }
    String d = permissionDrift.trim().toUpperCase(java.util.Locale.ROOT);
    if (!d.equals("REPORT") && !d.equals("RESET")) {
      throw new IllegalArgumentException("permissions drift must be report or reset, not " + permissionDrift);
    }
    return d;
  }

  /**
   * Starts a deployment. The idempotency key is derived from the manifest, stage and prune flag, so
   * running the same deploy twice starts it once.
   */
  public DeploymentResponse apply(JsonNode manifest, String stage, boolean prune) {
    return apply(manifest, stage, prune, null, null);
  }

  /** Same as {@link #apply(JsonNode, String, boolean)}, with the stage's variables and permission drift mode. */
  public DeploymentResponse apply(
      JsonNode manifest, String stage, boolean prune, Map<String, ?> variables, String permissionDrift) {
    return apply(manifest, stage, prune, variables, permissionDrift, null);
  }

  /** Same, with the stage's {@code allowPhonePurchase} ({@code null} leaves it out). */
  public DeploymentResponse apply(
      JsonNode manifest,
      String stage,
      boolean prune,
      Map<String, ?> variables,
      String permissionDrift,
      Boolean allowPhonePurchase) {
    return apply(manifest, stage, prune, variables, permissionDrift, allowPhonePurchase, false, false);
  }

  /**
   * Same, with {@code adopt} (take over resources already in the tenant under the project's names) and {@code
   * allowDestructive} (delete the columns the project dropped, with their data). The server refuses such a
   * deploy without them.
   */
  public DeploymentResponse apply(
      JsonNode manifest,
      String stage,
      boolean prune,
      Map<String, ?> variables,
      String permissionDrift,
      Boolean allowPhonePurchase,
      boolean adopt,
      boolean allowDestructive) {
    String key = idempotencyKey(manifest, stage, prune);
    return start(body(manifest, stage, prune, variables, permissionDrift, allowPhonePurchase, adopt, allowDestructive), key);
  }

  /** Starts a deployment of a manifest uploaded earlier as a file, named by its {@code sha256:<hex>} hash. */
  public DeploymentResponse applyUploaded(
      String manifestHash, String stage, boolean prune, Map<String, ?> variables, String permissionDrift) {
    return applyUploaded(manifestHash, stage, prune, variables, permissionDrift, null);
  }

  /** Same, with the stage's {@code allowPhonePurchase} ({@code null} leaves it out). */
  public DeploymentResponse applyUploaded(
      String manifestHash,
      String stage,
      boolean prune,
      Map<String, ?> variables,
      String permissionDrift,
      Boolean allowPhonePurchase) {
    return applyUploaded(manifestHash, stage, prune, variables, permissionDrift, allowPhonePurchase, false, false);
  }

  /** Same, with {@code adopt} and {@code allowDestructive}. */
  public DeploymentResponse applyUploaded(
      String manifestHash,
      String stage,
      boolean prune,
      Map<String, ?> variables,
      String permissionDrift,
      Boolean allowPhonePurchase,
      boolean adopt,
      boolean allowDestructive) {
    String key = idempotencyKey(client.json().getNodeFactory().textNode(manifestHash), stage, prune);
    ObjectNode body = body(null, stage, prune, variables, permissionDrift, allowPhonePurchase, adopt, allowDestructive);
    body.put("manifestHash", manifestHash);
    return start(body, key);
  }

  private DeploymentResponse start(ObjectNode body, String key) {
    body.put("idempotencyKey", key);
    JsonNode r =
        client.execute(
            ApiRequest.post("/clients/deploy/apply")
                .json(body)
                .options(withSource(RequestOptions.builder().idempotencyKey(key)).build())
                .build(),
            JsonNode.class);
    return client.convert(normalizePermissions(r), DeploymentResponse.class);
  }

  public DeploymentResponse getDeployment(String deploymentId) {
    return client.convert(
        normalizePermissions(client.execute(named(ApiRequest.get("/clients/deploy/deployments/" + enc(deploymentId))), JsonNode.class)),
        DeploymentResponse.class);
  }

  private static String enc(String s) {
    return java.net.URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
  }

  public DeploymentResponse waitForDeployment(String deploymentId, Duration interval, Duration timeout) {
    return Waiter.poll(
        () -> getDeployment(deploymentId),
        d -> d.getStatus() != null && FINISHED.contains(d.getStatus()),
        interval,
        timeout,
        client.sleeper(),
        "Deployment " + deploymentId);
  }

  /** Past deployments for a stage, newest first. */
  public Paginator<DeploymentResponse> deployments(String stage) {
    return Pagination.nextCursor(
        cursor ->
            client.execute(
                named(ApiRequest.get("/clients/deploy/deployments").query("stage", stage).query("cursor", cursor)),
                JsonNode.class),
        "items",
        n -> client.convert(normalizePermissions(n), DeploymentResponse.class));
  }

  /** Rolls a stage back to the last good deployment, or to {@code toDeploymentId}. */
  public DeploymentResponse rollback(String stage, String toDeploymentId) {
    ObjectNode body = client.json().createObjectNode();
    body.put("stage", stage);
    if (toDeploymentId != null) {
      body.put("toDeploymentId", toDeploymentId);
    }
    JsonNode r =
        client.execute(
            ApiRequest.post("/clients/deploy/rollback").json(body).options(withSource(RequestOptions.builder()).build()).build(),
            JsonNode.class);
    return client.convert(normalizePermissions(r), DeploymentResponse.class);
  }

  /**
   * What removing a whole project from a stage would delete or release, with table row counts. Needs a deploy key with
   * "Preview changes" or "Deploy".
   *
   * @param project the project's name (the manifest's {@code project})
   * @param revokeDeployKeys also revoke the company's deploy keys that deploy only this project
   */
  public RemovalPreview removePreview(String project, String stage, boolean revokeDeployKeys) {
    ObjectNode body = client.json().createObjectNode();
    body.put("project", Objects.requireNonNull(project, "project"));
    body.put("stage", Objects.requireNonNull(stage, "stage"));
    if (revokeDeployKeys) {
      body.put("revokeDeployKeys", true);
    }
    JsonNode r = client.execute(named(ApiRequest.post("/clients/deploy/remove/preview").json(body)), JsonNode.class);
    if (r instanceof ObjectNode o) {
      if (!o.hasNonNull("project")) {
        o.put("project", project);
      }
      if (!o.hasNonNull("stage")) {
        o.put("stage", stage);
      }
    }
    return RemovalPreview.from(r);
  }

  /**
   * Removes a whole project from a stage, exactly as {@code preview} showed: deletes everything the stage's deploy state
   * records (tables with all their rows) and releases what it adopted. Poll the result with {@link #waitForDeployment}.
   * Running it again finishes a removal that stopped part-way. Needs a deploy key with "Deploy".
   *
   * @param confirm the project's name, typed again
   */
  public DeploymentResponse remove(RemovalPreview preview, String confirm, boolean revokeDeployKeys) {
    Objects.requireNonNull(preview, "preview");
    if (preview.fingerprint() == null || preview.fingerprint().isBlank()) {
      throw new IllegalArgumentException("A removal needs the fingerprint of its preview.");
    }
    ObjectNode body = client.json().createObjectNode();
    body.put("project", preview.project());
    body.put("stage", preview.stage());
    body.put("confirm", Objects.requireNonNull(confirm, "confirm"));
    body.put("fingerprint", preview.fingerprint());
    if (revokeDeployKeys) {
      body.put("revokeDeployKeys", true);
    }
    JsonNode r =
        client.execute(
            ApiRequest.post("/clients/deploy/remove").json(body).options(withSource(RequestOptions.builder()).build()).build(),
            JsonNode.class);
    return client.convert(normalizePermissions(r), DeploymentResponse.class);
  }

  /**
   * Publishes what a stage has deployed as a version of the company's Marketplace listing. Needs a deploy key with
   * the "Publish to Marketplace" permission ({@code MARKETPLACE_PUBLISH}).
   *
   * @param body the request: {@code stage}, {@code slug}, the listing fields, {@code release} and the rest
   */
  public JsonNode publish(ObjectNode body) {
    return client.execute(
        ApiRequest.post("/clients/deploy/marketplace/publish").json(body).options(withSource(RequestOptions.builder()).build()).build(),
        JsonNode.class);
  }

  /**
   * Exports the tenant as a manifest plus file links.
   *
   * @param resources logical ids or kinds to export, with what they depend on, or {@code null} for everything
   */
  public ExportResponseDraft export(List<String> resources) {
    return export(resources, null);
  }

  /**
   * Same, for a stage: what comes back lines up with what that stage deployed.
   *
   * @param stage the stage whose logical ids to use, or {@code null} for any stage of this tenant
   */
  public ExportResponseDraft export(List<String> resources, String stage) {
    return client.execute(
        ApiRequest.get("/clients/deploy/export")
            .query("resources", resources == null || resources.isEmpty() ? null : String.join(",", resources))
            .query("include", "source,apps")
            .query("stage", stage)
            .options(named(RequestOptions.builder()).build())
            .build(),
        ExportResponseDraft.class);
  }

  /** Downloads an export file link (a short-lived URL; no key is sent). */
  public byte[] download(String url) {
    try {
      HttpResponse<byte[]> r =
          downloads.send(
              HttpRequest.newBuilder(URI.create(url)).timeout(client.timeout()).GET().build(),
              HttpResponse.BodyHandlers.ofByteArray());
      if (r.statusCode() / 100 != 2) {
        throw new IllegalStateException("Download failed with HTTP " + r.statusCode());
      }
      return r.body();
    } catch (IOException e) {
      throw new IllegalStateException("Download failed: " + e.getMessage(), e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted", e);
    }
  }

  static String idempotencyKey(JsonNode manifest, String stage, boolean prune) {
    try {
      MessageDigest d = MessageDigest.getInstance("SHA-256");
      d.update(manifest.toString().getBytes(StandardCharsets.UTF_8));
      d.update(("|" + stage + "|" + prune).getBytes(StandardCharsets.UTF_8));
      byte[] h = d.digest();
      // Format the first 16 bytes as a UUID-shaped string (version 4/variant bits set).
      h[6] = (byte) ((h[6] & 0x0f) | 0x40);
      h[8] = (byte) ((h[8] & 0x3f) | 0x80);
      String hex = HexFormat.of().formatHex(h, 0, 16);
      return hex.substring(0, 8) + "-" + hex.substring(8, 12) + "-" + hex.substring(12, 16) + "-" + hex.substring(16, 20) + "-" + hex.substring(20);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
