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

package com.autessa.rag;

import com.autessa.core.AutessaClient;
import com.autessa.core.pagination.Pagination;
import com.autessa.core.pagination.Paginator;
import com.autessa.generated.model.DriveDownloadUrlRequest;
import com.autessa.generated.model.DriveDownloadUrlResponse;
import com.autessa.generated.model.DriveFindRequest;
import com.autessa.generated.model.DriveGrepRequest;
import com.autessa.generated.model.DriveGrepResponse;
import com.autessa.generated.model.DriveLsRequest;
import com.autessa.generated.model.DriveNode;
import com.autessa.generated.model.DriveNodeRequest;
import com.autessa.generated.model.DriveReadRequest;
import com.autessa.generated.model.DriveReadResponse;
import com.autessa.generated.model.DriveSearchRequest;
import com.autessa.generated.model.DriveSearchResponse;
import com.autessa.generated.model.DriveStatResponse;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * Files in one Drive: list, find, grep, read and search, like a shell.
 *
 * <pre>{@code
 * Drive drive = rag.drive("drv_456");
 * for (DriveNode n : drive.ls("/Policies")) System.out.println(n.getPath());
 * System.out.println(drive.read("/Policies/late-fees.md").getText());
 * }</pre>
 */
public final class Drive {

  private final AutessaClient client;
  private final String driveId;

  Drive(AutessaClient client, String driveId) {
    this.client = client;
    this.driveId = driveId;
  }

  public String id() {
    return driveId;
  }

  /** The files and folders in a folder ({@code "/"} for the top). */
  public Paginator<DriveNode> ls(String path) {
    DriveLsRequest req = new DriveLsRequest().tableId(driveId).path(path);
    return Pagination.nextCursor(
        cursor -> client.post("/clients/autessadb-drive/ls", req.cursor(cursor), JsonNode.class),
        "items",
        n -> client.convert(n, DriveNode.class));
  }

  /** Files matching a name glob under a folder, e.g. {@code find("/", "*.pdf")}. */
  public Paginator<DriveNode> find(String path, String glob) {
    return find(new DriveFindRequest().path(path).glob(glob));
  }

  /** Files matching any find criteria (type, size, dates, ...). */
  public Paginator<DriveNode> find(DriveFindRequest request) {
    request.tableId(driveId);
    return Pagination.nextCursor(
        cursor -> client.post("/clients/autessadb-drive/find", request.cursor(cursor), JsonNode.class),
        "items",
        n -> client.convert(n, DriveNode.class));
  }

  public DriveStatResponse stat(String path) {
    return client.post(
        "/clients/autessadb-drive/stat", new DriveNodeRequest().tableId(driveId).path(path), DriveStatResponse.class);
  }

  /** Finds text in files (plain text, or a regex with {@link DriveGrepRequest#regex(Boolean)}). */
  public DriveGrepResponse grep(String pattern, String path) {
    return grep(new DriveGrepRequest().pattern(pattern).path(path));
  }

  public DriveGrepResponse grep(DriveGrepRequest request) {
    return client.post("/clients/autessadb-drive/grep", request.tableId(driveId), DriveGrepResponse.class);
  }

  /** A file's text (PDFs and documents are extracted). */
  public DriveReadResponse read(String path) {
    return read(new DriveReadRequest().path(path));
  }

  /** Reads pages ({@code "1-3"}) or lines ({@code "10-40"}) of a file. */
  public DriveReadResponse read(DriveReadRequest request) {
    return client.post("/clients/autessadb-drive/read", request.tableId(driveId), DriveReadResponse.class);
  }

  /** Raw Drive search. {@link Rag#search} returns the same results as uniform hits. */
  public DriveSearchResponse search(String query, int topK) {
    return client.post(
        "/clients/autessadb-drive/search",
        new DriveSearchRequest().tableId(driveId).query(query).topK(topK),
        DriveSearchResponse.class);
  }

  /** A short-lived download link. */
  public DriveDownloadUrlResponse downloadUrl(String path) {
    return client.post(
        "/clients/autessadb-drive/download-url",
        new DriveDownloadUrlRequest().tableId(driveId).path(path),
        DriveDownloadUrlResponse.class);
  }
}
