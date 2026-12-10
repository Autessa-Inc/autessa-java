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

/**
 * A deploy (or a diff with {@code failOnWiden}) refused to go on. Nothing was applied to that target.
 * It extends {@link IllegalStateException}, so code that caught that before still works.
 *
 * <p>{@link #exitCode()} is the code the Autessa CLIs use for the same refusal: 3 when a change widens
 * access, 4 when a change costs money, 5 when a change takes over an existing resource, 6 when a change
 * deletes data, 7 when the offline checks found a problem. When several apply, the lowest comes first.
 */
public class DeployRefusedException extends IllegalStateException {

  private static final long serialVersionUID = 1L;

  /** Why the deploy was refused. */
  public enum Reason {
    /** A change widens access; deploy needs {@code allowWiden}. */
    WIDENS(3, "allowWiden"),
    /** A change costs money (WILL PURCHASE); deploy needs {@code allowPurchase}. */
    PURCHASE(4, "allowPurchase"),
    /** A change takes over a resource already in the tenant (ADOPT); deploy needs {@code adopt}. */
    ADOPT(5, "adopt"),
    /** A change deletes columns and their data (DELETES DATA); deploy needs {@code allowDestructive}. */
    DESTRUCTIVE(6, "allowDestructive"),
    /** The offline checks found a problem; fix it, or deploy with {@code skipChecks}. */
    CHECKS(7, "skipChecks");

    private final int exitCode;
    private final String option;

    Reason(int exitCode, String option) {
      this.exitCode = exitCode;
      this.option = option;
    }

    /** The CLI exit code for this refusal. */
    public int exitCode() {
      return exitCode;
    }

    /** The option that allows it: {@code allowWiden}, {@code allowPurchase}, {@code adopt} or {@code allowDestructive}. */
    public String option() {
      return option;
    }
  }

  private final Reason reason;
  private final String target;
  private final int changes;

  public DeployRefusedException(Reason reason, String target, int changes, String message) {
    super(message);
    this.reason = reason;
    this.target = target;
    this.changes = changes;
  }

  public Reason reason() {
    return reason;
  }

  /** The stage (and tenant) that was not deployed; {@code null} for a diff over several targets. */
  public String target() {
    return target;
  }

  /** How many changes caused the refusal. */
  public int changes() {
    return changes;
  }

  /** 3 (widens access), 4 (costs money), 5 (adopts), 6 (deletes data) or 7 (offline checks), as in the CLIs. */
  public int exitCode() {
    return reason.exitCode();
  }
}
