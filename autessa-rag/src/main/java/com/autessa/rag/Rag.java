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
import com.autessa.core.http.ApiRequest;
import com.autessa.core.pagination.Pagination;
import com.autessa.core.pagination.Paginator;
import com.autessa.generated.model.ColumnValue;
import com.autessa.generated.model.DriveSearchRequest;
import com.autessa.generated.model.DriveSearchResponse;
import com.autessa.generated.model.DriveSearchResponseAllOfResults;
import com.autessa.generated.model.TableGetRowRequest;
import com.autessa.generated.model.TableGetRowResponse;
import com.autessa.generated.model.TableIndexRecordRequest;
import com.autessa.generated.model.TableIndexRecordResponse;
import com.autessa.generated.model.TableInsertRowRequest;
import com.autessa.generated.model.TableInsertRowResponse;
import com.autessa.generated.model.TableQueryRequest;
import com.autessa.generated.model.TableQueryResponse;
import com.autessa.generated.model.TableRow;
import com.autessa.generated.model.TableSearchRequest;
import com.autessa.generated.model.TableSearchResponse;
import com.autessa.generated.model.TableSearchResponseAllOfResults;
import com.autessa.generated.model.TableUpdateRowRequest;
import com.autessa.generated.model.TableUpdateRowResponse;
import com.autessa.generated.model.WhereGroup;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Retrieval over your AutessaDB tables and Drive.
 *
 * <pre>{@code
 * Rag rag = Rag.fromEnv();
 * SearchResult r = rag.search(SearchRequest.drive("drv_456", "late fee policy").topK(3));
 * r.hits().forEach(h -> System.out.println(h.score() + "  " + h.source()));
 * }</pre>
 *
 * <p>The key you use must be allowed on the table or drive. Each call sends {@code resourceId} for
 * you.
 */
public final class Rag {

  private static final Set<String> DRIVE_SERVER_FILTERS = Set.of("path", "glob", "mode");

  private final AutessaClient client;

  public Rag(AutessaClient client) {
    this.client = Objects.requireNonNull(client, "client").forFeature("rag");
  }

  public static Rag fromEnv() {
    return new Rag(AutessaClient.fromEnv());
  }

  /** Drive calls (ls, find, grep, read, search) for one drive. */
  public Drive drive(String driveId) {
    return new Drive(client, driveId);
  }

  // ---------------------------------------------------------------- search

  /** Searches a table or a Drive and returns hits in one shape. */
  public SearchResult search(SearchRequest request) {
    List<Hit> hits =
        request.source() == SearchRequest.Source.TABLE ? searchTable(request) : searchDrive(request);
    List<Hit> kept = new ArrayList<>();
    for (Hit h : hits) {
      if (matches(h, request)) {
        kept.add(h);
      }
    }
    return new SearchResult(kept.size() > request.topK() ? kept.subList(0, request.topK()) : kept);
  }

  private List<Hit> searchTable(SearchRequest request) {
    if (request.column() == null) {
      throw new IllegalArgumentException("Table searches need the column to search: SearchRequest.table(...).column(\"body\")");
    }
    TableSearchRequest body =
        new TableSearchRequest()
            .tableId(request.id())
            .query(request.query())
            .columnName(request.column())
            .limit(request.topK());
    if (request.scoreThreshold() != null) {
      body.scoreThreshold(java.math.BigDecimal.valueOf(request.scoreThreshold()));
    }
    TableSearchResponse res = client.post("/clients/autessadb/search", body, TableSearchResponse.class);
    List<Hit> hits = new ArrayList<>();
    if (res.getResults() == null) {
      return hits;
    }
    for (TableSearchResponseAllOfResults r : res.getResults()) {
      Map<String, Object> metadata = new LinkedHashMap<>();
      String text = null;
      List<String> texts = new ArrayList<>();
      if (r.getRowData() != null) {
        for (Map.Entry<String, ColumnValue> e : r.getRowData().entrySet()) {
          Object plain = Values.plain(e.getValue());
          if (e.getKey().equals(request.column()) && plain instanceof String s) {
            text = s;
          } else {
            metadata.put(e.getKey(), plain);
            if (e.getValue() != null && e.getValue().getTextValue() != null) {
              texts.add(e.getValue().getTextValue());
            }
          }
        }
      }
      if (r.getRank() != null) {
        metadata.put("rank", r.getRank());
      }
      if (text == null) {
        text = String.join("\n", texts);
      }
      hits.add(
          new Hit(
              String.valueOf(r.getRecordId()),
              r.getScore() == null ? 0 : r.getScore().doubleValue(),
              text,
              "table:" + request.id(),
              metadata));
    }
    return hits;
  }

  private List<Hit> searchDrive(SearchRequest request) {
    DriveSearchRequest body = new DriveSearchRequest().tableId(request.id()).query(request.query()).topK(request.topK());
    Map<String, Object> f = request.filters();
    if (f.get("path") != null) {
      body.path(String.valueOf(f.get("path")));
    }
    if (f.get("glob") != null) {
      body.glob(String.valueOf(f.get("glob")));
    }
    if (f.get("mode") != null) {
      body.mode(DriveSearchRequest.ModeEnum.fromValue(String.valueOf(f.get("mode")).toLowerCase(java.util.Locale.ROOT)));
    }
    DriveSearchResponse res = client.post("/clients/autessadb-drive/search", body, DriveSearchResponse.class);
    List<Hit> hits = new ArrayList<>();
    if (res.getResults() == null) {
      return hits;
    }
    for (DriveSearchResponseAllOfResults r : res.getResults()) {
      Map<String, Object> metadata = new LinkedHashMap<>();
      metadata.put("nodeId", r.getNodeId());
      putIfSet(metadata, "page", r.getPage());
      putIfSet(metadata, "lineStart", r.getLineStart());
      putIfSet(metadata, "lineEnd", r.getLineEnd());
      putIfSet(metadata, "match", r.getSource());
      String id = r.getNodeId() + ":" + (r.getPage() == null ? "" : r.getPage()) + ":" + (r.getLineStart() == null ? "" : r.getLineStart());
      hits.add(
          new Hit(id, r.getScore() == null ? 0 : r.getScore().doubleValue(), r.getSnippet(), r.getPath(), metadata));
    }
    return hits;
  }

  private static boolean matches(Hit h, SearchRequest request) {
    for (Map.Entry<String, Object> e : request.filters().entrySet()) {
      if (request.source() == SearchRequest.Source.DRIVE && DRIVE_SERVER_FILTERS.contains(e.getKey())) {
        continue;
      }
      Object actual = h.metadata().get(e.getKey());
      if (actual == null || !String.valueOf(actual).equals(String.valueOf(e.getValue()))) {
        return false;
      }
    }
    return true;
  }

  private static void putIfSet(Map<String, Object> m, String k, Object v) {
    if (v != null) {
      m.put(k, v);
    }
  }

  // ---------------------------------------------------------------- rows

  /**
   * Rows matching the filters, fetched page by page as you iterate.
   *
   * <pre>{@code
   * for (TableRow row : rag.query("tbl_123", Values.all(Values.eq("status", "OPEN")))) { ... }
   * }</pre>
   */
  public Paginator<TableRow> query(String tableId, WhereGroup... where) {
    TableQueryRequest req = new TableQueryRequest().tableId(tableId);
    for (WhereGroup g : where) {
      req.addWhereGroupsItem(g);
    }
    return query(req);
  }

  /** Rows for a full query (order, page size, ...), fetched page by page. */
  public Paginator<TableRow> query(TableQueryRequest request) {
    return Pagination.nextCursor(
        cursor -> {
          request.cursor(cursor);
          return client.post("/clients/autessadb/query", request, JsonNode.class);
        },
        "rows",
        n -> client.convert(n, TableRow.class));
  }

  /** One page of a query, with totals when {@code includeTotal} is set. */
  public TableQueryResponse queryPage(TableQueryRequest request) {
    return client.post("/clients/autessadb/query", request, TableQueryResponse.class);
  }

  public TableRow getRow(String tableId, int rowId) {
    return client
        .post("/clients/autessadb/get-single-row", new TableGetRowRequest().tableId(tableId).rowId(rowId), TableGetRowResponse.class)
        .getRow();
  }

  /** Inserts a row. Build values with {@link Values}. Returns the new row id. */
  public TableInsertRowResponse insertRow(String tableId, Map<String, ColumnValue> values) {
    return client.post(
        "/clients/autessadb/insert",
        new TableInsertRowRequest().tableId(tableId).values(new LinkedHashMap<>(values)),
        TableInsertRowResponse.class);
  }

  public TableUpdateRowResponse updateRow(String tableId, int rowId, Map<String, ColumnValue> values) {
    return client.post(
        "/clients/autessadb/update",
        new TableUpdateRowRequest().tableId(tableId).rowId(rowId).values(new LinkedHashMap<>(values)),
        TableUpdateRowResponse.class);
  }

  /** Re-indexes one row now, so search finds its latest content. */
  public TableIndexRecordResponse indexRecord(String tableId, int rowId) {
    return client.post(
        "/clients/autessadb/index-record",
        new TableIndexRecordRequest().tableId(tableId).rowId(rowId),
        TableIndexRecordResponse.class);
  }
}
