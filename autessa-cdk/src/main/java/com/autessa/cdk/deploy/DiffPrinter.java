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

import com.autessa.generated.model.Change;
import com.autessa.generated.model.DeploymentResponse;
import com.autessa.generated.model.DriftedPermission;
import com.autessa.generated.model.PermissionDelta;
import com.autessa.generated.model.PreviewResponse;
import java.util.ArrayList;
import java.util.List;

/**
 * Prints a deploy preview as a short, readable plan:
 *
 * <pre>
 * !! WILL PURCHASE: this deploy would buy a phone number (costs money) on dev !!
 * Stage dev: 1 to create, 1 to update, 1 to delete, 4 unchanged
 *   + table          tickets
 *   ~ tool           triage                 source
 *   - agent          old-bot
 *   ~ grant          agents-use-support     level VIEW -&gt; ADMIN   WIDENS
 *   + phoneNumber    main-line              WILL PURCHASE a number in area code 206
 *   + tables         orders                 Already in this tenant under this name.   ADOPT
 *   ~ tables         notes                  -column old (deletes its data)   DELETES DATA
 *
 * 1 change widens access (marked WIDENS). Review it before you deploy.
 * 1 change WILL PURCHASE (costs money). deploy refuses it unless allowPurchase is set.
 * 1 change takes over an existing resource (marked ADOPT). deploy refuses it unless adopt is set.
 * 1 change deletes columns and their data (marked DELETES DATA). deploy refuses it unless allowDestructive is set.
 * </pre>
 */
public final class DiffPrinter {

  /** Narrowest first. REVEAL (a secret's value seen, not only used) ranks above the rest. */
  private static final List<String> LEVELS = List.of("VIEW", "USE", "EDIT", "ADMIN", "REVEAL");

  private DiffPrinter() {}

  /** The marker on a change that costs money (today only buying a phone number). */
  public static final String WILL_PURCHASE = "WILL PURCHASE";

  /** The marker on a change that takes over a resource already in the tenant. */
  public static final String ADOPT = "ADOPT";

  /** The marker on a change that deletes data. */
  public static final String DELETES_DATA = "DELETES DATA";

  /** The server's mark in {@code fields} on an adopted resource. The change is marked, so it's left out of the field list. */
  private static final String ADOPT_FIELD = "ADOPT existing resource";

  /**
   * Counts from one preview. {@code purchases} counts the changes that cost money, {@code adopts} those that
   * take over an existing resource, and {@code destructive} those that delete data.
   */
  public record Summary(
      int creates, int updates, int deletes, int unchanged, int widens, int drifted, int purchases, int adopts, int destructive) {

    public Summary(int creates, int updates, int deletes, int unchanged, int widens, int drifted) {
      this(creates, updates, deletes, unchanged, widens, drifted, 0);
    }

    public Summary(int creates, int updates, int deletes, int unchanged, int widens, int drifted, int purchases) {
      this(creates, updates, deletes, unchanged, widens, drifted, purchases, 0, 0);
    }

    public boolean hasChanges() {
      return creates + updates + deletes > 0;
    }
  }

  public static Summary summarize(PreviewResponse preview) {
    int c = 0;
    int u = 0;
    int d = 0;
    int n = 0;
    int w = 0;
    int buy = 0;
    int adopts = 0;
    int destructive = 0;
    for (Change ch : changes(preview)) {
      switch (ch.getAction()) {
        case CREATE -> c++;
        case UPDATE -> u++;
        case DELETE -> d++;
        default -> n++;
      }
      if (widens(ch)) {
        w++;
      }
      if (costBearing(ch)) {
        buy++;
      }
      if (adopted(ch)) {
        adopts++;
      }
      if (destructive(ch)) {
        destructive++;
      }
    }
    if (buy == 0 && Boolean.TRUE.equals(preview.getCostBearing())) {
      buy = 1;
    }
    if (adopts == 0 && Boolean.TRUE.equals(preview.getAdopts())) {
      adopts = 1;
    }
    if (destructive == 0 && Boolean.TRUE.equals(preview.getDestructive())) {
      destructive = 1;
    }
    int drift = preview.getDriftedPermissions() == null ? 0 : preview.getDriftedPermissions().size();
    return new Summary(c, u, d, n, w, drift, buy, adopts, destructive);
  }

  public static String print(String label, PreviewResponse preview) {
    Summary s = summarize(preview);
    StringBuilder sb = new StringBuilder();
    if (s.purchases() > 0) {
      sb.append("!! ").append(WILL_PURCHASE).append(": this deploy would buy ")
          .append(s.purchases() == 1 ? "a phone number" : s.purchases() + " phone numbers")
          .append(" (costs money) on ").append(label).append(" !!\n");
    }
    sb.append("Stage ").append(label).append(": ");
    if (!s.hasChanges()) {
      sb.append("no changes");
      if (s.unchanged() > 0) {
        sb.append(" (").append(s.unchanged()).append(" unchanged)");
      }
      sb.append('\n');
    } else {
      sb.append(s.creates()).append(" to create, ")
          .append(s.updates()).append(" to update, ")
          .append(s.deletes()).append(" to delete, ")
          .append(s.unchanged()).append(" unchanged\n");
    }
    for (Change ch : changes(preview)) {
      if (ch.getAction() == Change.ActionEnum.NOOP) {
        continue;
      }
      sb.append(line(ch)).append('\n');
    }
    List<Change> kept = changes(preview).stream().filter(DiffPrinter::keptWithoutPrune).toList();
    if (!kept.isEmpty()) {
      sb.append("\nTaken out of the project, but still in Autessa. deploy deletes them only when prune is set:\n");
      kept.forEach(ch -> sb.append("  - ").append(ch.getKind()).append(' ').append(ch.getLogicalId()).append('\n'));
    }
    if (s.widens() > 0) {
      sb.append('\n')
          .append(s.widens())
          .append(s.widens() == 1 ? " change widens" : " changes widen")
          .append(" access (marked WIDENS). Review before you deploy.\n");
    }
    if (s.purchases() > 0) {
      sb.append('\n')
          .append(s.purchases())
          .append(s.purchases() == 1 ? " change " : " changes ")
          .append(WILL_PURCHASE)
          .append(" (costs money). deploy refuses ")
          .append(s.purchases() == 1 ? "it" : "them")
          .append(" unless allowPurchase is set, and the stage must set allowPhonePurchase: true.\n");
    }
    if (s.adopts() > 0) {
      sb.append('\n')
          .append(s.adopts())
          .append(s.adopts() == 1 ? " change takes over an existing resource" : " changes take over existing resources")
          .append(" (marked ").append(ADOPT).append("), and the project's version replaces ")
          .append(s.adopts() == 1 ? "it" : "them")
          .append(". deploy refuses ")
          .append(s.adopts() == 1 ? "it" : "them")
          .append(" unless adopt is set.\n");
    }
    if (s.destructive() > 0) {
      sb.append('\n')
          .append(s.destructive())
          .append(s.destructive() == 1 ? " change deletes" : " changes delete")
          .append(" columns and their data (marked ").append(DELETES_DATA).append("). deploy refuses ")
          .append(s.destructive() == 1 ? "it" : "them")
          .append(" unless allowDestructive is set.\n");
    }
    if (preview.getWarnings() != null && !preview.getWarnings().isEmpty()) {
      sb.append("\nWarnings:\n");
      preview.getWarnings().forEach(w -> sb.append("  ! ").append(w).append('\n'));
    }
    if (s.drifted() > 0) {
      sb.append("\nPermissions changed in Autessa outside this project (drift):\n");
      preview.getDriftedPermissions().forEach(dp -> sb.append(drift(dp)).append('\n'));
    }
    return sb.toString();
  }

  /** What the project no longer has, and the deploy leaves in Autessa. */
  private static boolean keptWithoutPrune(Change ch) {
    return ch.getAction() == Change.ActionEnum.NOOP && ch.getNote() != null && ch.getNote().contains("kept because prune is off");
  }

  /**
   * What a finished deployment has to say, one line each: what Autessa made (an external agent's {@code firewallId}), and warnings that
   * the preview didn't have.
   *
   * @param preview the preview that was printed before the deploy, or null
   */
  public static List<String> outcome(DeploymentResponse deployment, PreviewResponse preview) {
    List<String> said = preview == null || preview.getWarnings() == null ? List.of() : preview.getWarnings();
    List<String> out = new ArrayList<>();
    for (Change ch : deployment.getChanges() == null ? List.<Change>of() : deployment.getChanges()) {
      String id = ch.getLogicalId() == null ? "" : ch.getLogicalId();
      if (ch.getOutputs() != null) {
        ch.getOutputs().forEach((name, value) -> out.add(id + ": " + name + " " + value));
      }
      for (String w : ch.getWarnings() == null ? List.<String>of() : ch.getWarnings()) {
        if (said.stream().noneMatch(s -> s.contains("\"" + id + "\"") && s.endsWith(w))) {
          out.add("warning: " + id + ": " + w);
        }
      }
    }
    return out;
  }

  static String line(Change ch) {
    String symbol =
        switch (ch.getAction()) {
          case CREATE -> "+";
          case DELETE -> "-";
          case UPDATE -> "~";
          default -> " ";
        };
    StringBuilder sb = new StringBuilder();
    sb.append("  ").append(symbol).append(' ').append(pad(ch.getKind(), 16)).append(' ').append(pad(ch.getLogicalId(), 22));
    String detail = detail(ch);
    if (!detail.isEmpty()) {
      sb.append(' ').append(detail);
    }
    if (widens(ch)) {
      sb.append("   WIDENS");
    }
    if (adopted(ch)) {
      sb.append("   ").append(ADOPT);
    }
    if (destructive(ch)) {
      sb.append("   ").append(DELETES_DATA);
    }
    return sb.toString().stripTrailing();
  }

  private static String detail(Change ch) {
    PermissionDelta p = ch.getPermission();
    if (changesAccess(ch)) {
      String who = p.getSubject() == null || p.getSubject().isBlank() ? "" : p.getSubject() + " ";
      boolean levels = isLevel(p.getBefore()) && isLevel(p.getAfter());
      return who + (levels ? "level " : "") + orNone(p.getBefore()) + " -> " + orNone(p.getAfter());
    }
    if (costBearing(ch)) {
      // The note says what is bought ("WILL PURCHASE a number in area code 206"); it always leads.
      String note = ch.getNote() == null ? "" : ch.getNote().trim();
      return note.startsWith(WILL_PURCHASE) ? note : note.isEmpty() ? WILL_PURCHASE : WILL_PURCHASE + " " + note;
    }
    List<String> fields = ch.getFields() == null ? List.of() : ch.getFields().stream().filter(f -> !ADOPT_FIELD.equals(f)).toList();
    if (!fields.isEmpty()) {
      return String.join(", ", fields);
    }
    if (ch.getNote() != null && !ch.getNote().isBlank()) {
      return ch.getNote();
    }
    return "";
  }

  /** One drifted permission: changed in Autessa outside the project; REPORT lists it, RESET removes it. */
  static String drift(DriftedPermission dp) {
    StringBuilder sb = new StringBuilder("  ! ");
    sb.append(pad(dp.getLogicalId(), 22)).append(' ').append(dp.getSubject() == null ? "" : dp.getSubject());
    if (dp.getLevel() != null) {
      sb.append(" level ").append(dp.getLevel());
    }
    if (dp.getResolution() != null) {
      sb.append(" (").append(dp.getResolution()).append(')');
    }
    return sb.toString().stripTrailing();
  }

  /**
   * True when a change gives someone access they did not have. The server says so in {@code widens}; when a
   * server leaves it out, access levels are compared here (VIEW &lt; USE &lt; EDIT &lt; ADMIN &lt; REVEAL).
   */
  public static boolean widens(Change ch) {
    PermissionDelta p = ch.getPermission();
    if (p == null) {
      return false;
    }
    if (p.getWidens() != null) {
      return p.getWidens();
    }
    if (p.getAfter() == null || p.getAfter().isBlank()) {
      return false;
    }
    if (p.getBefore() == null || p.getBefore().isBlank()) {
      return true;
    }
    return LEVELS.indexOf(p.getAfter()) > LEVELS.indexOf(p.getBefore());
  }

  /**
   * True when the change's permission changes access. A preview also reports a permission it leaves as it is (a
   * role kept because prune is off: the same before and after), which is no access change.
   */
  public static boolean changesAccess(Change ch) {
    PermissionDelta p = ch.getPermission();
    if (p == null) {
      return false;
    }
    return !java.util.Objects.equals(blankToNull(p.getBefore()), blankToNull(p.getAfter())) || Boolean.TRUE.equals(p.getWidens());
  }

  /** A single level name such as USE (or nothing), as opposed to a role's permissions written out. */
  private static boolean isLevel(String s) {
    return s == null || s.isBlank() || s.strip().matches("[A-Za-z_]+");
  }

  private static String blankToNull(String s) {
    return s == null || s.isBlank() ? null : s.strip();
  }

  /** True when applying the change costs money: {@code costBearing}, or a note that starts with WILL PURCHASE. */
  public static boolean costBearing(Change ch) {
    if (ch.getCostBearing() != null) {
      return ch.getCostBearing();
    }
    return ch.getNote() != null && ch.getNote().startsWith(WILL_PURCHASE);
  }

  /** True when the deploy takes over a resource already in the tenant under this name. */
  public static boolean adopted(Change ch) {
    return Boolean.TRUE.equals(ch.getAdopted()) || (ch.getFields() != null && ch.getFields().contains(ADOPT_FIELD));
  }

  /** True when applying the change deletes data. */
  public static boolean destructive(Change ch) {
    return Boolean.TRUE.equals(ch.getDestructive());
  }

  private static String orNone(String level) {
    return level == null || level.isBlank() ? "none" : level;
  }

  private static List<Change> changes(PreviewResponse p) {
    return p.getChanges() == null ? List.of() : p.getChanges();
  }

  private static String compact(Object o) {
    return o == null ? "none" : String.valueOf(o);
  }

  private static String pad(String s, int n) {
    String v = s == null ? "" : s;
    return v.length() >= n ? v : v + " ".repeat(n - v.length());
  }
}
