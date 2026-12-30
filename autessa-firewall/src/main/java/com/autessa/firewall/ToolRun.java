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
package com.autessa.firewall;

import com.autessa.generated.model.FirewallCantVerify;
import java.util.Map;

/**
 * What came of one tool call.
 *
 * @param ok true: give the model {@code result}. False: give it {@code text}
 * @param result what the tool returned. Null when not {@code ok}
 * @param text what the model reads instead. Null when {@code ok}
 * @param args the arguments that count for this call. Keep them in the conversation's history instead of the ones the
 *     model sent
 * @param ran whether the tool ran just now. False too when a result that waited was handed out. With an {@code error}
 *     from {@link Firewall#runAutessaTool}, true means that it may have
 * @param waits the tool ran and its result waits here. The same call, made again, asks for it without running the tool
 *     again
 * @param verification how asking the person ended, or {@code null} when they weren't asked
 * @param cantVerify the person has to verify and can't: why, and until when. Else {@code null}
 * @param error the check failed: why. With {@code failOpen} the tool may have run all the same. Else {@code null}
 * @param isError {@link Firewall#runAutessaTool} only: {@code result} is an error that the tool reported
 */
public record ToolRun(
    boolean ok,
    Object result,
    String text,
    Map<String, Object> args,
    boolean ran,
    boolean waits,
    VerificationOutcome verification,
    FirewallCantVerify cantVerify,
    RuntimeException error,
    boolean isError) {}
