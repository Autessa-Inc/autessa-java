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

package com.autessa.core.http;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Builds a {@code multipart/form-data} body. */
public final class Multipart {

  private final String boundary = "autessa-" + UUID.randomUUID();
  private final ByteArrayOutputStream out = new ByteArrayOutputStream();
  private boolean finished;

  public static Multipart create() {
    return new Multipart();
  }

  /** Adds a plain field. */
  public Multipart field(String name, String value, String contentType) {
    startPart(name, null, contentType);
    write(value.getBytes(StandardCharsets.UTF_8));
    write("\r\n");
    return this;
  }

  public Multipart field(String name, String value) {
    return field(name, value, null);
  }

  /** Adds a file part. */
  public Multipart file(String name, String filename, String contentType, byte[] content) {
    startPart(
        name,
        filename == null ? "file" : filename,
        contentType == null ? "application/octet-stream" : contentType);
    write(content);
    write("\r\n");
    return this;
  }

  public String contentType() {
    return "multipart/form-data; boundary=" + boundary;
  }

  public byte[] toBytes() {
    if (!finished) {
      write("--" + boundary + "--\r\n");
      finished = true;
    }
    return out.toByteArray();
  }

  private void startPart(String name, String filename, String contentType) {
    if (finished) {
      throw new IllegalStateException("Multipart body is already finished");
    }
    StringBuilder sb = new StringBuilder();
    sb.append("--").append(boundary).append("\r\n");
    sb.append("Content-Disposition: form-data; name=\"").append(escape(name)).append('"');
    if (filename != null) {
      sb.append("; filename=\"").append(escape(filename)).append('"');
    }
    sb.append("\r\n");
    if (contentType != null) {
      sb.append("Content-Type: ").append(contentType).append("\r\n");
    }
    sb.append("\r\n");
    write(sb.toString());
  }

  private static String escape(String s) {
    return s.replace("\"", "%22").replace("\r", "").replace("\n", "");
  }

  private void write(String s) {
    write(s.getBytes(StandardCharsets.UTF_8));
  }

  private void write(byte[] b) {
    out.write(b, 0, b.length);
  }
}
