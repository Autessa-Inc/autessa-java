"use strict";
var AutessaHarness = (() => {
  var __defProp = Object.defineProperty;
  var __getOwnPropDesc = Object.getOwnPropertyDescriptor;
  var __getOwnPropNames = Object.getOwnPropertyNames;
  var __hasOwnProp = Object.prototype.hasOwnProperty;
  var __defNormalProp = (obj, key, value) => key in obj ? __defProp(obj, key, { enumerable: true, configurable: true, writable: true, value }) : obj[key] = value;
  var __export = (target, all) => {
    for (var name in all)
      __defProp(target, name, { get: all[name], enumerable: true });
  };
  var __copyProps = (to, from, except, desc) => {
    if (from && typeof from === "object" || typeof from === "function") {
      for (let key of __getOwnPropNames(from))
        if (!__hasOwnProp.call(to, key) && key !== except)
          __defProp(to, key, { get: () => from[key], enumerable: !(desc = __getOwnPropDesc(from, key)) || desc.enumerable });
    }
    return to;
  };
  var __toCommonJS = (mod) => __copyProps(__defProp({}, "__esModule", { value: true }), mod);
  var __publicField = (obj, key, value) => __defNormalProp(obj, typeof key !== "symbol" ? key + "" : key, value);

  // src/harness/core/index.ts
  var core_exports = {};
  __export(core_exports, {
    AgentRunner: () => AgentRunner,
    BASE62: () => BASE62,
    Backend: () => Backend,
    BankError: () => BankError,
    DEFAULT_CLOCK: () => DEFAULT_CLOCK,
    DEFAULT_MAX_ITERATIONS: () => DEFAULT_MAX_ITERATIONS,
    DEFAULT_MAX_TOOLS: () => DEFAULT_MAX_TOOLS,
    DEFAULT_TIME_LIMIT_SECONDS: () => DEFAULT_TIME_LIMIT_SECONDS,
    DEV_BAR: () => DEV_BAR,
    DEV_LIBRARY_MARKER: () => DEV_LIBRARY_MARKER,
    DbError: () => DbError,
    FIREWALL_SETTINGS: () => FIREWALL_SETTINGS,
    FakeBank: () => FakeBank,
    HARNESS_VERSION: () => HARNESS_VERSION,
    MAX_RESOURCES: () => MAX_RESOURCES,
    MODEL_TURN_PATH: () => MODEL_TURN_PATH,
    NO_MODEL_ACCESS: () => NO_MODEL_ACCESS,
    PRELUDE: () => PRELUDE,
    REDACTED: () => REDACTED,
    SDK_METHODS: () => SDK_METHODS,
    SDK_SOURCE: () => SDK_SOURCE,
    Session: () => Session,
    allPassed: () => allPassed,
    applyDevDoc: () => applyDevDoc,
    applyStubs: () => applyStubs,
    checkManifest: () => checkManifest,
    createSession: () => createSession,
    defaultActors: () => defaultActors,
    devLibrary: () => devLibrary,
    findUnknownSdkUses: () => findUnknownSdkUses,
    firewallProblems: () => firewallProblems,
    formatChecks: () => formatChecks,
    formatReport: () => formatReport,
    handleHttp: () => handleHttp,
    isSdkBranch: () => isSdkBranch,
    isSdkMethod: () => isSdkMethod,
    mismatch: () => mismatch,
    modelTurnFailure: () => modelTurnFailure,
    needsDeployedAgent: () => needsDeployedAgent,
    parseDuration: () => parseDuration,
    randomBytesArgs: () => randomBytesArgs,
    randomTokenArgs: () => randomTokenArgs,
    runCaseFile: () => runCaseFile,
    sdkStubProblem: () => sdkStubProblem,
    stubMatches: () => stubMatches,
    suggestSdkMethod: () => suggestSdkMethod,
    triggerMatches: () => triggerMatches,
    unknownSdkMessage: () => unknownSdkMessage,
    urlMatches: () => urlMatches,
    withDevBar: () => withDevBar,
    wrapScript: () => wrapScript
  });

  // src/harness/core/db.ts
  var DbError = class extends Error {
    constructor(message, code = "DB_ERROR") {
      super(message);
      __publicField(this, "code", code);
    }
  };
  var REDACTED = "\u2022\u2022\u2022 masked";
  var DEFAULT_PAGE_SIZE = 100;
  var MAX_PAGE_SIZE = 500;
  var APPEND_ONLY_ERROR = "This table is append-only: rows can be inserted and read but never updated or deleted.";
  var INSERT_OUT_OF_SCOPE = "You can't add this row because you wouldn't be able to see it.";
  var UPDATE_OUT_OF_SCOPE = "You can't save this change because the row would no longer match what you're allowed to change.";
  var FILE_TYPES = /* @__PURE__ */ new Set(["FILE", "IMAGE", "VIDEO", "AUDIO"]);
  var RESERVED = ["id", "created_at", "updated_at"];
  function tableDefOf(raw, id) {
    const schema = raw.schema ?? {};
    const rawColumns = schema.columnDefinitions ?? raw.columns ?? [];
    const columns = rawColumns.map((c) => {
      const d = c.defaultValue ?? c.default;
      const col = {
        name: String(c.columnName ?? c.name),
        type: String(c.columnType ?? c.type ?? "SHORT_TEXT"),
        required: c.required === true || c.nullable === false,
        defaultValue: d && typeof d === "object" && !Array.isArray(d) ? cellValue(d) : d ?? null,
        masked: c.masked === true
      };
      const options = c.allowedValues ?? c.options;
      if (Array.isArray(options)) col.options = options.map(String);
      return col;
    });
    return {
      logicalId: String(raw.logicalId),
      id,
      name: String(schema.tableName ?? raw.name ?? raw.logicalId),
      columns,
      byName: new Map(columns.map((c) => [c.name, c])),
      appendOnly: schema.appendOnly === true || raw.appendOnly === true,
      ...schema.rowShares ? { rowShares: { group: schema.rowShares.group, groupColumn: schema.rowShares.groupColumn } } : {}
    };
  }
  function cellValue(c) {
    if (c === null || typeof c !== "object") return c ?? null;
    for (const k of ["textValue", "integerValue", "floatValue", "booleanValue", "multiSelectValue", "filePath"]) {
      if (c[k] !== void 0 && c[k] !== null) return c[k];
    }
    return null;
  }
  function coerce(table, col, value) {
    if (value === null || value === void 0) return null;
    const bad = (want) => new DbError(`Column '${col.name}' of ${table.logicalId} needs ${want}, got ${JSON.stringify(value)}.`, "BAD_VALUE");
    if (col.type === "INTEGER") {
      const n = typeof value === "string" && value.trim() !== "" ? Number(value) : value;
      if (typeof n !== "number" || !Number.isInteger(n)) throw bad("a whole number");
      return n;
    }
    if (col.type === "FLOAT") {
      const n = typeof value === "string" && value.trim() !== "" ? Number(value) : value;
      if (typeof n !== "number" || !Number.isFinite(n)) throw bad("a number");
      return n;
    }
    if (col.type === "BOOLEAN") {
      if (value === true || value === "true") return true;
      if (value === false || value === "false") return false;
      throw bad("true or false");
    }
    if (col.type === "MULTI_SELECT") {
      const list = Array.isArray(value) ? value.map(String) : [String(value)];
      for (const v of list) if (col.options && !col.options.includes(v)) throw bad(`one of ${col.options.join(", ")}`);
      return list;
    }
    if (typeof value === "object") throw bad("text");
    const text = String(value);
    if (col.type === "SINGLE_SELECT" && col.options && !col.options.includes(text)) throw bad(`one of ${col.options.join(", ")}`);
    return text;
  }
  function toCell(col, value) {
    const cell = { columnType: col.type };
    if (value === null || value === void 0) return cell;
    if (col.type === "INTEGER") cell.integerValue = value;
    else if (col.type === "FLOAT") cell.floatValue = value;
    else if (col.type === "BOOLEAN") cell.booleanValue = value;
    else if (col.type === "MULTI_SELECT") cell.multiSelectValue = value;
    else if (FILE_TYPES.has(col.type)) cell.filePath = value;
    else cell.textValue = value;
    return cell;
  }
  function escapeRe(s) {
    return s.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
  }
  function likeRe(pattern, flags) {
    return new RegExp(`^${escapeRe(pattern).replace(/%/g, "[\\s\\S]*").replace(/_/g, "[\\s\\S]")}$`, flags);
  }
  function compare(a, b) {
    if (typeof a === "number" || typeof b === "number") {
      const x = Number(a);
      const y = Number(b);
      if (!Number.isNaN(x) && !Number.isNaN(y)) return x - y;
    }
    const s = String(a);
    const t = String(b);
    return s < t ? -1 : s > t ? 1 : 0;
  }
  var same = (a, b) => a === b || String(a) === String(b);
  function reservedValue(row, column) {
    return column === "id" ? row.id : column === "created_at" ? row.createdAt : column === "updated_at" ? row.updatedAt : row.values[column];
  }
  function matches(row, table, c) {
    const v = reservedValue(row, c.columnName);
    const empty = v === null || v === void 0;
    const list = () => Array.isArray(c.value) ? c.value : [c.value];
    const any = (f) => Array.isArray(v) ? v.some(f) : f(v);
    switch (String(c.operator).toUpperCase()) {
      case "EQUALS":
        return !empty && any((x) => same(x, c.value));
      case "NOT_EQUALS":
        return !empty && !any((x) => same(x, c.value));
      case "GREATER_THAN":
        return !empty && compare(v, c.value) > 0;
      case "LESS_THAN":
        return !empty && compare(v, c.value) < 0;
      case "GREATER_THAN_OR_EQUAL":
        return !empty && compare(v, c.value) >= 0;
      case "LESS_THAN_OR_EQUAL":
        return !empty && compare(v, c.value) <= 0;
      case "LIKE":
        return !empty && likeRe(String(c.value), "").test(String(v));
      case "ILIKE":
        return !empty && likeRe(String(c.value), "i").test(String(v));
      case "CONTAINS":
        return !empty && String(v).includes(String(c.value));
      case "STARTS_WITH":
        return !empty && String(v).startsWith(String(c.value));
      case "ENDS_WITH":
        return !empty && String(v).endsWith(String(c.value));
      case "ICONTAINS":
        return !empty && String(v).toLowerCase().includes(String(c.value).toLowerCase());
      case "IN":
        return !empty && list().some((x) => any((y) => same(y, x)));
      case "NOT_IN":
        return !empty && !list().some((x) => any((y) => same(y, x)));
      case "BETWEEN":
        return !empty && compare(v, list()[0]) >= 0 && compare(v, list()[1]) <= 0;
      case "IS_NULL":
        return empty;
      case "IS_NOT_NULL":
        return !empty;
      default:
        throw new DbError(`Unknown operator "${c.operator}" on ${table.logicalId}.${c.columnName}.`, "BAD_OPERATOR");
    }
  }
  function rowMatches(row, table, p) {
    const groups = p.whereGroups ?? [];
    if (!groups.length) return true;
    const one = (g) => {
      const conds = g.conditions ?? [];
      if (!conds.length) return true;
      return String(g.logicalOperator ?? "AND").toUpperCase() === "OR" ? conds.some((c) => matches(row, table, c)) : conds.every((c) => matches(row, table, c));
    };
    return String(p.groupsLogicalOperator ?? "AND").toUpperCase() === "OR" ? groups.some(one) : groups.every(one);
  }
  function normalizePredicate(p, where) {
    if (p === null || p === void 0) return null;
    if (typeof p !== "object") throw new DbError(`${where}: a row predicate must be an object.`, "BAD_PREDICATE");
    if (p.kind === "ROW_SHARE") return { whereGroups: [], rowShare: { keys: [] } };
    if (p.kind !== void 0) throw new DbError(`${where}: row predicate kind "${String(p.kind)}" isn't one a project can use.`, "BAD_PREDICATE");
    if (p.whereGroups) return p.whereGroups.length ? p : null;
    if (p.column === void 0) throw new DbError(`${where}: a row predicate needs column and equals (or whereGroups).`, "BAD_PREDICATE");
    const condition = p.equals !== void 0 ? { columnName: p.column, operator: "EQUALS", value: p.equals } : { columnName: p.column, operator: String(p.operator ?? "EQUALS"), value: p.value };
    return { whereGroups: [{ logicalOperator: "AND", conditions: [condition] }] };
  }
  var PLACEHOLDERS = {
    "{{user.id}}": (i) => i.id,
    "{{principal.id}}": (i) => i.id,
    $CURRENT_USER_ID: (i) => i.id,
    "{{user.email}}": (i) => i.email,
    "{{principal.email}}": (i) => i.email,
    $CURRENT_USER_EMAIL: (i) => i.email,
    $CURRENT_USER_TEAMS: (i) => i.teams,
    $CURRENT_USER_ROLES: (i) => i.companyRoles,
    $CURRENT_CUSTOMAPP_USER_ID: (i) => i.appUserId
  };
  function bindPredicate(p, identity) {
    if (p.rowShare) {
      if (identity.kind !== "USER" || identity.isAppUser || !identity.id) return null;
      return { ...p, rowShare: { keys: shareKeysOf(identity) } };
    }
    let unbound = false;
    const bind = (v) => {
      if (Array.isArray(v)) return v.flatMap((x) => bind(x));
      if (typeof v === "string") {
        const f = PLACEHOLDERS[v.trim()];
        if (f) {
          const value = f(identity);
          if (value === null || value === void 0) unbound = true;
          return value;
        }
        if (v.startsWith("$CURRENT_")) unbound = true;
      }
      return v;
    };
    const whereGroups = p.whereGroups.map((g) => ({ ...g, conditions: (g.conditions ?? []).map((c) => ({ ...c, value: bind(c.value) })) }));
    return unbound ? null : { ...p, whereGroups };
  }
  function shareKeysOf(identity) {
    return [`U:${identity.id}`, ...identity.teams.map((t) => `T:${t}`), "C:company"];
  }
  function resolveAccess(identity, policies) {
    const open = { exempt: false, denyAll: false, rows: null, columns: /* @__PURE__ */ new Map(), preImage: [], postImage: [], checked: false };
    if (identity.kind === "OWNER" || identity.kind === "SYSTEM") return { ...open, exempt: true };
    if (identity.kind === "ANONYMOUS") return { ...open, denyAll: true };
    if (!policies.length) return open;
    const access = { ...open, rows: [] };
    if (identity.kind === "USER" && !identity.isAppUser && identity.id) access.writerKey = `U:${identity.id}`;
    let everyRow = false;
    for (const policy of policies) {
      if (policy.rowPredicate === null) {
        everyRow = true;
        continue;
      }
      const bound = bindPredicate(policy.rowPredicate, identity);
      if (bound) access.rows.push(bound);
    }
    if (everyRow) access.rows = null;
    else if (!access.rows.length) access.denyAll = true;
    const rank = (v) => v === void 0 ? 0.5 : ["VISIBLE", "MASKED", "HIDDEN"].indexOf(v);
    for (const policy of policies) {
      for (const rule of policy.columnRules) {
        const prior = access.columns.get(rule.columnName);
        if (!prior) {
          access.columns.set(rule.columnName, { ...rule });
          continue;
        }
        const winner = rank(rule.visibility) < rank(prior.visibility) ? rule : prior;
        access.columns.set(rule.columnName, { ...winner, writable: prior.writable || rule.writable });
      }
    }
    let admitsAll = false;
    for (const policy of policies) {
      const custom = policy.writeCheck === "CUSTOM" && policy.writePredicate !== null;
      const stored = custom ? policy.writePredicate : policy.rowPredicate;
      if (stored === null) {
        admitsAll = true;
        continue;
      }
      if (policy.writeCheck !== "NONE") access.checked = true;
      const bound = bindPredicate(stored, identity);
      if (bound?.rowShare) bound.rowShare = { ...bound.rowShare, write: true };
      if (bound) (policy.writeCheck === "NONE" ? access.preImage : access.postImage).push(bound);
    }
    if (admitsAll) access.checked = false;
    return access;
  }
  function maskText(text, strategy, hash) {
    if (strategy === "LAST_FOUR") return text.length <= 4 ? REDACTED : `\u2022\u2022\u2022 ${text.slice(-4)}`;
    if (strategy === "HASH") return hash(text);
    return REDACTED;
  }
  function copyRow(r) {
    return { ...r, values: JSON.parse(JSON.stringify(r.values)) };
  }
  var Store = class {
    constructor(now, hash) {
      __publicField(this, "now", now);
      __publicField(this, "hash", hash);
      __publicField(this, "tables", /* @__PURE__ */ new Map());
      /** Row shares (row-sharing tables). */
      __publicField(this, "shares", []);
      __publicField(this, "data", /* @__PURE__ */ new Map());
      __publicField(this, "nextId", 1);
    }
    add(def) {
      this.tables.set(def.logicalId, def);
      this.data.set(def.logicalId, []);
    }
    rows(table) {
      return this.data.get(table.logicalId);
    }
    /** Every table's rows, deep-copied, with the id counter, so a test can go back to this point. */
    dump() {
      const rows = {};
      for (const [k, list] of this.data) rows[k] = list.map(copyRow);
      return { rows, nextId: this.nextId, shares: this.shares.map((x) => ({ ...x })) };
    }
    restore(state) {
      for (const k of this.data.keys()) this.data.set(k, (state.rows[k] ?? []).map(copyRow));
      this.nextId = state.nextId;
      this.shares = (state.shares ?? []).map((x) => ({ ...x }));
    }
    /** A row is in an access predicate's scope: its where-groups match, or (ROW_SHARE) it is shared with the caller. */
    inScope(row, table, p) {
      if (!p.rowShare) return rowMatches(row, table, p);
      const { keys, write } = p.rowShare;
      const groupKey = this.groupKeyOf(table, row);
      return this.shares.some((s) => keys.includes(s.principalKey) && (!write || s.role === "EDITOR") && (s.kind === "ROW" && s.table === table.logicalId && same(s.rowId, row.id) || s.kind === "GROUP" && groupKey !== null && s.group === table.rowShares?.group && s.key === groupKey));
    }
    /** The row's share-group key, or null when the table has no share group or the row has no key. */
    groupKeyOf(table, row) {
      const column = table.rowShares?.group ? table.rowShares.groupColumn : void 0;
      const value = column ? row.values[column] : null;
      return value === null || value === void 0 || value === "" ? null : String(value);
    }
    /**
     * Shares a new row of a row-sharing table with its writer, as the platform does: a new share group is claimed (EDITOR on
     * the group), a row with no group key is shared on its own, and a group that has shares, or rows, is never claimed.
     */
    shareWithWriter(table, row, access) {
      if (!table.rowShares || !access.writerKey) return;
      const key = this.groupKeyOf(table, row);
      if (key === null) {
        this.shares.push({ id: `rs_${this.shares.length + 1}`, kind: "ROW", table: table.logicalId, rowId: row.id, principalKey: access.writerKey, role: "EDITOR" });
        return;
      }
      const group = table.rowShares.group;
      if (this.shares.some((s) => s.kind === "GROUP" && s.group === group && s.key === key)) return;
      if (this.rows(table).some((r) => r !== row && this.groupKeyOf(table, r) === key)) return;
      this.shares.push({ id: `rs_${this.shares.length + 1}`, kind: "GROUP", group, key, principalKey: access.writerKey, role: "EDITOR" });
    }
    /** Builds a row: defaults, types and required columns, as an insert does. */
    build(table, plain) {
      const values = {};
      for (const k of Object.keys(plain)) {
        if (k === "id") continue;
        const col = table.byName.get(k);
        if (!col) throw new DbError(`Column '${k}' not found in schema of ${table.logicalId}.`, "UNKNOWN_COLUMN");
        values[k] = coerce(table, col, plain[k]);
      }
      for (const col of table.columns) {
        if (values[col.name] === void 0) values[col.name] = col.defaultValue === null ? null : coerce(table, col, col.defaultValue);
        if (col.required && values[col.name] === null) throw new DbError(`Column '${col.name}' of ${table.logicalId} is required.`, "REQUIRED_COLUMN");
      }
      const at = this.now();
      const id = typeof plain["id"] === "number" ? plain["id"] : this.nextId;
      this.nextId = Math.max(this.nextId, id) + 1;
      return { id, createdAt: at, updatedAt: at, values };
    }
    /** Test setup: rows go in directly, with no access checks. */
    seed(table, plain) {
      const row = this.build(table, plain);
      this.rows(table).push(row);
      return row;
    }
    scope(table, access) {
      if (access.denyAll) return [];
      const rows = this.rows(table);
      return access.rows === null ? rows : rows.filter((r) => access.rows.some((p) => this.inScope(r, table, p)));
    }
    /** What a row looks like to this identity: hidden columns gone, masked ones transformed. */
    present(table, row, access) {
      const out = {};
      for (const col of table.columns) {
        const value = row.values[col.name];
        const rule = access.columns.get(col.name);
        if (access.exempt || !rule?.visibility && !col.masked || rule?.visibility === "VISIBLE") {
          out[col.name] = toCell(col, value);
          continue;
        }
        if (rule?.visibility === "HIDDEN") continue;
        const cell = { columnType: col.type };
        if (typeof value === "string") cell.textValue = maskText(value, rule ? rule.maskStrategy : "REDACT", this.hash);
        out[col.name] = cell;
      }
      return out;
    }
    wireRow(table, row, access) {
      return { id: row.id, createdAt: row.createdAt, updatedAt: row.updatedAt, columnData: this.present(table, row, access) };
    }
    /** A write response's flat row: column to value, as this identity sees it. */
    flat(table, row, access) {
      const shown = this.present(table, row, access);
      const out = { id: row.id };
      for (const k of Object.keys(shown)) out[k] = cellValue(shown[k]);
      return out;
    }
    readable(table, column, access) {
      if (access.exempt || RESERVED.includes(column)) return;
      const rule = access.columns.get(column);
      const col = table.byName.get(column);
      if (rule ? rule.visibility !== "VISIBLE" : col?.masked) throw new DbError(`You don't have access to column \u201C${column}\u201D.`, "COLUMN_NOT_READABLE");
    }
    writeViolations(columns, access) {
      if (access.exempt) return [];
      const out = [];
      for (const c of columns) {
        const rule = access.columns.get(c);
        if (!rule) continue;
        if (rule.visibility === "HIDDEN") out.push(`Column '${c}' is not accessible`);
        else if (!rule.writable) out.push(`Column '${c}' is read-only for your role`);
      }
      return out;
    }
    query(table, req, access) {
      const predicate = { whereGroups: req.whereGroups ?? [], groupsLogicalOperator: req.groupsLogicalOperator };
      for (const g of predicate.whereGroups) for (const c of g.conditions ?? []) this.readable(table, c.columnName, access);
      const orderBy = req.orderBy ?? [];
      for (const o of orderBy) this.readable(table, o.columnName, access);
      const filtered = this.scope(table, access).filter((r) => rowMatches(r, table, predicate));
      const terms = orderBy.length ? orderBy : [{ columnName: "created_at", direction: "DESC" }, { columnName: "id", direction: "DESC" }];
      const sorted = [...filtered].sort((a, b) => {
        for (const t of terms) {
          const x = reservedValue(a, t.columnName);
          const y = reservedValue(b, t.columnName);
          const dir = String(t.direction ?? "ASC").toUpperCase() === "DESC" ? -1 : 1;
          if (x === null || x === void 0) {
            if (y !== null && y !== void 0) return dir;
            continue;
          }
          if (y === null || y === void 0) return -dir;
          const d = compare(x, y);
          if (d !== 0) return d * dir;
        }
        return 0;
      });
      const requested = req.pageSize === void 0 || req.pageSize === null || req.pageSize === "" ? DEFAULT_PAGE_SIZE : Number(req.pageSize);
      const size = Math.max(1, Math.min(requested, MAX_PAGE_SIZE));
      const cursorMode = req.cursor !== void 0 && req.cursor !== null && req.cursor !== "";
      const start = cursorMode ? Number(req.cursor) : Math.max(0, (Number(req.page ?? 1) - 1) * size);
      const page = sorted.slice(start, start + size);
      const hasMore = start + size < sorted.length;
      const wantTotal = !cursorMode || req.includeTotal === true || req.includeTotal === "true";
      const hidden = new Set(access.exempt ? [] : [...access.columns].filter(([, r]) => r.visibility === "HIDDEN").map(([k]) => k));
      return {
        rows: page.map((r) => this.wireRow(table, r, access)),
        totalCount: wantTotal ? sorted.length : null,
        currentPage: cursorMode ? null : Number(req.page ?? 1),
        totalPages: wantTotal ? Math.ceil(sorted.length / size) : null,
        nextCursor: hasMore ? String(start + size) : null,
        hasMore,
        schema: { columnDefinitions: table.columns.filter((c) => !hidden.has(c.name)).map((c) => ({ columnName: c.name, columnType: c.type, masked: c.masked })) }
      };
    }
    plainValues(table, cells) {
      if (!cells || typeof cells !== "object" || Array.isArray(cells)) throw new DbError(`values for ${table.logicalId} must be an object of column cells.`, "BAD_VALUE");
      const out = {};
      for (const k of Object.keys(cells)) out[k] = cellValue(cells[k]);
      return out;
    }
    insert(table, cells, access) {
      const plain = this.plainValues(table, cells);
      const violations = this.writeViolations(Object.keys(plain), access);
      if (violations.length) throw new DbError(violations.join("; "), "COLUMN_NOT_WRITABLE");
      const before = this.nextId;
      const row = this.build(table, plain);
      const sharesBefore = this.shares.length;
      this.shareWithWriter(table, row, access);
      if (!access.exempt && (access.denyAll || access.rows !== null && !access.rows.some((p) => this.inScope(row, table, p)))) {
        this.nextId = before;
        this.shares.length = sharesBefore;
        throw new DbError(INSERT_OUT_OF_SCOPE, "ROW_OUT_OF_SCOPE");
      }
      this.rows(table).push(row);
      return row;
    }
    update(table, rowId, cells, access) {
      if (table.appendOnly) throw new DbError(APPEND_ONLY_ERROR, "APPEND_ONLY");
      const plain = this.plainValues(table, cells);
      if (!Object.keys(plain).length) throw new DbError(`Update on ${table.logicalId} has no values.`, "BAD_VALUE");
      const violations = this.writeViolations(Object.keys(plain), access);
      if (violations.length) throw new DbError(violations.join("; "), "COLUMN_NOT_WRITABLE");
      const row = this.scope(table, access).find((r) => same(r.id, rowId));
      if (!row) throw new DbError(`Row with ID ${String(rowId)} not found`, "ROW_NOT_FOUND");
      const values = { ...row.values };
      for (const k of Object.keys(plain)) {
        const col = table.byName.get(k);
        if (!col) throw new DbError(`Column '${k}' not found in schema of ${table.logicalId}.`, "UNKNOWN_COLUMN");
        values[k] = coerce(table, col, plain[k]);
        if (col.required && values[k] === null) throw new DbError(`Column '${k}' of ${table.logicalId} is required.`, "REQUIRED_COLUMN");
      }
      const next = { ...row, values, updatedAt: this.now() };
      if (!access.exempt && access.checked) {
        const ok = access.preImage.some((p) => this.inScope(row, table, p)) || access.postImage.some((p) => this.inScope(next, table, p));
        if (!ok) throw new DbError(UPDATE_OUT_OF_SCOPE, "ROW_OUT_OF_SCOPE");
      }
      const oldRow = { ...row };
      Object.assign(row, next);
      return { oldRow, newRow: row };
    }
    delete(table, predicate, access) {
      if (table.appendOnly) throw new DbError(APPEND_ONLY_ERROR, "APPEND_ONLY");
      const gone = this.scope(table, access).filter((r) => rowMatches(r, table, predicate));
      const ids = new Set(gone.map((r) => r.id));
      this.data.set(table.logicalId, this.rows(table).filter((r) => !ids.has(r.id)));
      return gone;
    }
  };

  // src/harness/core/prelude.ts
  var PRELUDE = String.raw`(function (bridge, configJson) {
  'use strict';
  var parse = JSON.parse, stringify = JSON.stringify, S = String, Err = Error, RealDate = Date;
  var config = parse(configJson);
  var g = globalThis;

  function call(op, args) {
    var r = parse(bridge(op, stringify(args === undefined ? null : args)));
    if (r.thrown) {
      var E = g[r.thrown.name] || Err;
      throw new E(r.thrown.message);
    }
    return r.value;
  }
  function define(name, value) {
    Object.defineProperty(g, name, { value: value, writable: true, configurable: true, enumerable: false });
  }
  var frozen = Object.freeze;
  function text(args) {
    var out = [];
    for (var i = 0; i < args.length; i++) out.push(S(args[i]));
    return out.join(' ');
  }
  function orNull(v) { return v === undefined ? null : v; }

  // Globals a browser or Node has and the platform's engine does not.
  ['WebAssembly', 'setTimeout', 'setInterval', 'clearTimeout', 'clearInterval', 'setImmediate', 'clearImmediate',
   'queueMicrotask', 'fetch', 'XMLHttpRequest', 'require', 'module', 'process', 'global', 'Buffer', 'window',
   'document'].forEach(function (k) {
    try { delete g[k]; } catch (e) { /* not there */ }
  });

  // A fake clock and a repeatable Math.random.
  var FakeDate = (function () {
    function D() {
      if (!new.target) return new RealDate(call('clock.now')).toString();
      if (arguments.length === 0) return Reflect.construct(RealDate, [call('clock.now')], new.target);
      return Reflect.construct(RealDate, Array.prototype.slice.call(arguments), new.target);
    }
    Object.setPrototypeOf(D, RealDate);
    D.prototype = RealDate.prototype;
    D.now = function () { return call('clock.now'); };
    return D;
  })();
  Object.defineProperty(RealDate.prototype, 'constructor', { value: FakeDate, writable: true, configurable: true });
  define('Date', FakeDate);
  var seed = config.seed >>> 0;
  Math.random = function () {
    seed = (seed + 0x6D2B79F5) >>> 0;
    var t = seed;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };

  function log(level) { return function () { call('console', [level, text(arguments)]); }; }
  define('console', frozen({ log: log('LOG'), info: log('INFO'), warn: log('WARN'), error: log('ERROR'), debug: log('DEBUG') }));
  define('print', function () { call('print', text(arguments)); });

  var finalResponse = null;
  function serialize(v) {
    if (v === null || v === undefined) return null;
    if (typeof v === 'string') return v;
    if (typeof v === 'object') { try { return stringify(v); } catch (e) { return S(v); } }
    return S(v);
  }
  define('response', frozen({
    setResponse: function (v) { finalResponse = serialize(v); call('response', finalResponse); },
    getFinalResponse: function () { return finalResponse; }
  }));

  var vars = config.variables;
  var own = Object.prototype.hasOwnProperty;
  define('variables', frozen({
    get: function (k) { return own.call(vars, k) ? vars[k] : null; },
    has: function (k) { return own.call(vars, k); },
    keys: function () { return Object.keys(vars); },
    size: function () { return Object.keys(vars).length; }
  }));

  define('tools', frozen({
    invokeById: function (id, json) { return call('tools.invokeById', [orNull(id), orNull(json)]); },
    invokeAll: function (json) { return call('tools.invokeAll', orNull(json)); },
    lastInvocationId: function () { return call('tools.lastInvocationId'); }
  }));
  define('agents', frozen({
    invoke: function (id, message, images, promptVariables) { return call('agents.invoke', [orNull(id), orNull(message), orNull(images), orNull(promptVariables)]); },
    invokeAll: function (json) { return call('agents.invokeAll', orNull(json)); }
  }));
  define('llm', frozen({
    invoke: function (system, user, maxTokens) { return call('llm.invoke', [orNull(system), orNull(user), orNull(maxTokens)]); }
  }));
  function http(method) {
    return function (request, body) { return call('api', [method.toUpperCase(), orNull(request), orNull(body)]); };
  }
  define('api', frozen({ get: http('get'), post: http('post'), put: http('put'), patch: http('patch'), delete: http('delete') }));
  define('secrets', frozen({
    ref: function (name, opts) { return call('secrets.ref', [orNull(name), orNull(opts)]); },
    verifyHmacSha256: function (name, message, signature) { return call('secrets.verifyHmac', [orNull(name), orNull(message), orNull(signature), { encoding: 'HEX' }]); },
    verifyHmac: function (name, message, signature, opts) { return call('secrets.verifyHmac', [orNull(name), orNull(message), orNull(signature), orNull(opts)]); },
    hmac: function (name, message, opts) { return call('secrets.hmac', [orNull(name), orNull(message), orNull(opts)]); },
    signJwtHs256: function (name, a, b) { return call('secrets.signJwt', b === undefined ? [orNull(name), null, orNull(a)] : [orNull(name), orNull(a), b]); }
  }));
  define('cryptoUtils', frozen({
    hmac: function (key, message, algorithm, encoding) { return call('crypto.hmac', [key, message, algorithm === undefined ? 'SHA256' : algorithm, encoding === undefined ? 'HEX' : encoding]); },
    sha256Hex: function (m) { return call('crypto.hash', [m, 'HEX']); },
    sha256Base64: function (m) { return call('crypto.hash', [m, 'BASE64']); },
    sha256: function (m, encoding) { return call('crypto.hash', [m, encoding === undefined ? 'HEX' : encoding]); },
    // Constant time in the host; null or undefined on either side is false, as on the platform.
    timingSafeEqual: function (a, b) { return call('crypto.timingSafeEqual', [a === undefined ? null : a, b === undefined ? null : b]); },
    // Secure randomness (the platform's SecureRandom; here the host's). Not seeded: unlike Math.random, never repeatable.
    randomToken: function (length, alphabet) { return call('crypto.randomToken', [orNull(length), orNull(alphabet)]); },
    randomBytes: function (n, encoding) { return call('crypto.randomBytes', [orNull(n), orNull(encoding)]); },
    randomUUID: function () { return call('crypto.randomUUID', []); }
  }));
  function num(v) {
    var n = Number(v);
    if (typeof v === 'string' && (v.trim() === '' || Number.isNaN(n))) throw new Err('For input string: "' + v + '"');
    return n;
  }
  define('mathUtils', frozen({
    add: function (a, b) { return num(a) + num(b); },
    subtract: function (a, b) { return a - b; },
    multiply: function (a, b) { return a * b; },
    divide: function (a, b) { if (b === 0) throw new Err('Division by zero'); return a / b; },
    power: function (a, b) { return Math.pow(a, b); },
    sqrt: function (a) { if (a < 0) throw new Err('Cannot calculate square root of negative number'); return Math.sqrt(a); },
    random: function () { return Math.random(); },
    randomBetween: function (min, max) { return min + Math.random() * (max - min); }
  }));
  define('waitUtils', frozen({ sleep: function (ms) { call('wait', ms); } }));
  function helper(name) {
    return new Proxy({}, { get: function (t, m) {
      if (typeof m !== 'string') return undefined;
      return function () { return call('helper', [name, m, Array.prototype.slice.call(arguments)]); };
    } });
  }
  ['connector', 'bank', 'payments', 'db', 'queues', 'vault', 'computePlan', 'metrics', 'telehealth', 'notify', 'files', 'buckets'].forEach(function (k) { define(k, helper(k)); });

  // autessa.<namespace>.<method>(body, opts): every call returns the {ok, data, errors} envelope.
  function sdk(path) {
    function f(body, opts) { return call('sdk', [path.join('.'), body === undefined ? {} : body, orNull(opts)]); }
    return new Proxy(f, { get: function (t, m) {
      if (typeof m !== 'string') return undefined;
      return sdk(path.concat([m]));
    } });
  }
  define('autessa', sdk([]));
})`;
  function wrapScript(source) {
    return `try {
    ${source}
} catch (error) {
    if (error.stack) {
        console.error(error.stack);
    } else {
        console.error(error.name + ':', error.message);
    }
    throw error;
}
`;
  }

  // src/harness/core/sdk-methods.json
  var sdk_methods_default = {
    about: "GENERATED by scripts/sync-autessascript-sdk.mjs. Every autessa.* method an AutessaScript tool can call at runtime (the scriptable endpoints of the source manifest, camelCased like the runtime does). Do not edit by hand.",
    source: {
      name: "Autessa platform AutessaScript SDK manifest",
      date: "2026-12-28"
    },
    count: 747,
    methods: [
      "agentFirewall.approveChallenge",
      "agentFirewall.challenge",
      "agentFirewall.clearSession",
      "agentFirewall.createPassphrase",
      "agentFirewall.decide",
      "agentFirewall.deletePassphrase",
      "agentFirewall.deletePolicy",
      "agentFirewall.deleteTool",
      "agentFirewall.denyChallenge",
      "agentFirewall.events",
      "agentFirewall.getPolicy",
      "agentFirewall.inspect",
      "agentFirewall.listPolicies",
      "agentFirewall.listTools",
      "agentFirewall.passphrases",
      "agentFirewall.putPolicy",
      "agentFirewall.putTool",
      "agentFirewall.rotateWordOfDay",
      "agentFirewall.rulesPreview",
      "agentFirewall.simulationsStart",
      "agentFirewall.totpConfirm",
      "agentFirewall.totpEnroll",
      "agentFirewall.totpRemove",
      "agentFirewall.totpResetSubject",
      "agentFirewall.totpStatus",
      "agentFirewall.updatePassphrase",
      "agentFirewall.voiceGenerateAudioUploadLink",
      "agentFirewall.voiceScore",
      "agentFirewall.wordOfDay",
      "agents.all",
      "agents.conversations.conversation",
      "agents.conversations.history",
      "agents.create",
      "agents.delete",
      "agents.execute",
      "agents.executeClose",
      "agents.executeCreate",
      "agents.generateAudioUploadLink",
      "agents.generateFileUploadLink",
      "agents.generateImageUploadLink",
      "agents.get",
      "agents.getSharingDetails",
      "agents.publish",
      "agents.rollback",
      "agents.share",
      "agents.statistics",
      "agents.submitEvaluation",
      "agents.update",
      "agents.versions",
      "app.accessTokens.create",
      "app.accessTokens.getLink",
      "app.accessTokens.list",
      "app.accessTokens.restore",
      "app.accessTokens.revoke",
      "app.accessTokens.rotate",
      "app.all",
      "app.checkSlug",
      "app.clone",
      "app.create",
      "app.delete",
      "app.domains.add",
      "app.domains.remove",
      "app.domains.status",
      "app.domains.verify",
      "app.get",
      "app.getAppInfo",
      "app.getSharingDetails",
      "app.notifications.send",
      "app.publish",
      "app.publishStatus",
      "app.rollback",
      "app.share",
      "app.update",
      "app.versions",
      "app.visibleUrls",
      "autessadb.accessLog.list",
      "autessadb.analytics.addColumns",
      "autessadb.analytics.appendRows",
      "autessadb.analytics.archive.deleteArchived",
      "autessadb.analytics.archive.restore",
      "autessadb.analytics.archive.segments",
      "autessadb.analytics.ask",
      "autessadb.analytics.backend.get",
      "autessadb.analytics.backend.set",
      "autessadb.analytics.cancel",
      "autessadb.analytics.create",
      "autessadb.analytics.createAgentTools",
      "autessadb.analytics.deleteRows",
      "autessadb.analytics.derive",
      "autessadb.analytics.describe",
      "autessadb.analytics.estimate",
      "autessadb.analytics.inferSchema",
      "autessadb.analytics.jobDownloadUrl",
      "autessadb.analytics.jobResults",
      "autessadb.analytics.jobStatus",
      "autessadb.analytics.jobs",
      "autessadb.analytics.legalHolds.get",
      "autessadb.analytics.legalHolds.list",
      "autessadb.analytics.load",
      "autessadb.analytics.loadFromS3",
      "autessadb.analytics.loadFromTable",
      "autessadb.analytics.loadFromUrl",
      "autessadb.analytics.preview",
      "autessadb.analytics.query",
      "autessadb.analytics.setLifecycle",
      "autessadb.analytics.setRetention",
      "autessadb.analytics.sources.add",
      "autessadb.analytics.sources.delete",
      "autessadb.analytics.sources.list",
      "autessadb.analytics.sources.setup",
      "autessadb.analytics.suggestSemantics",
      "autessadb.analytics.updatePartitioning",
      "autessadb.analytics.updateSemantics",
      "autessadb.analytics.uploads.abort",
      "autessadb.analytics.uploads.complete",
      "autessadb.analytics.uploads.create",
      "autessadb.analytics.uploads.partUrls",
      "autessadb.analytics.uploads.progress",
      "autessadb.analytics.uploads.resume",
      "autessadb.analytics.uploads.start",
      "autessadb.drive.access",
      "autessadb.drive.buildFile",
      "autessadb.drive.buildStatus",
      "autessadb.drive.comments.add",
      "autessadb.drive.comments.delete",
      "autessadb.drive.comments.edit",
      "autessadb.drive.comments.list",
      "autessadb.drive.comments.resolve",
      "autessadb.drive.create",
      "autessadb.drive.downloadUrl",
      "autessadb.drive.edit",
      "autessadb.drive.emptyTrash",
      "autessadb.drive.fetch",
      "autessadb.drive.find",
      "autessadb.drive.grep",
      "autessadb.drive.links.create",
      "autessadb.drive.links.list",
      "autessadb.drive.links.open",
      "autessadb.drive.links.revoke",
      "autessadb.drive.ls",
      "autessadb.drive.mkdir",
      "autessadb.drive.move",
      "autessadb.drive.pull",
      "autessadb.drive.purge",
      "autessadb.drive.push",
      "autessadb.drive.read",
      "autessadb.drive.rename",
      "autessadb.drive.restore",
      "autessadb.drive.search",
      "autessadb.drive.settingsGet",
      "autessadb.drive.settingsUpdate",
      "autessadb.drive.shares.list",
      "autessadb.drive.shares.remove",
      "autessadb.drive.shares.sharedWithCompany",
      "autessadb.drive.shares.sharedWithMe",
      "autessadb.drive.shares.upsert",
      "autessadb.drive.stat",
      "autessadb.drive.status",
      "autessadb.drive.transferOwner",
      "autessadb.drive.trash",
      "autessadb.drive.trashList",
      "autessadb.drive.tree",
      "autessadb.drive.upload",
      "autessadb.drive.uploads.abort",
      "autessadb.drive.uploads.append",
      "autessadb.drive.uploads.commit",
      "autessadb.drive.uploads.completeMultipart",
      "autessadb.drive.uploads.create",
      "autessadb.drive.uploads.partUrls",
      "autessadb.drive.uploads.progress",
      "autessadb.drive.uploads.resume",
      "autessadb.drive.usage",
      "autessadb.drive.versions.list",
      "autessadb.drive.versions.restore",
      "autessadb.drive.write",
      "autessadb.query.aggregate",
      "autessadb.query.batchDelete",
      "autessadb.query.batchUpdate",
      "autessadb.query.bulkDeleteByIds",
      "autessadb.query.bulkInsert",
      "autessadb.query.bulkUpdateByIds",
      "autessadb.query.changeHistory",
      "autessadb.query.changeHistoryCheck",
      "autessadb.query.changeMatching",
      "autessadb.query.changeMatchingCancel",
      "autessadb.query.changeMatchingProgress",
      "autessadb.query.chooseContentOffer",
      "autessadb.query.contentOffers",
      "autessadb.query.deleteRow",
      "autessadb.query.generateUploadLink",
      "autessadb.query.getData",
      "autessadb.query.getSingleRow",
      "autessadb.query.insert",
      "autessadb.query.joinQuery",
      "autessadb.query.query",
      "autessadb.query.semanticSearch",
      "autessadb.query.update",
      "autessadb.roles.create",
      "autessadb.roles.delete",
      "autessadb.roles.get",
      "autessadb.roles.list",
      "autessadb.roles.update",
      "autessadb.shares.list",
      "autessadb.shares.share",
      "autessadb.shares.unshare",
      "autessadb.tables.all",
      "autessadb.tables.cliDelete",
      "autessadb.tables.create",
      "autessadb.tables.get",
      "autessadb.tables.getSharingDetails",
      "autessadb.tables.listDeleted",
      "autessadb.tables.restore",
      "autessadb.tables.secureRowIds",
      "autessadb.tables.secureRowIdsStatus",
      "autessadb.tables.share",
      "autessadb.tables.updateSchema",
      "autessadb.tables.updateSettings",
      "autessadb.trigger.add",
      "autessadb.trigger.all",
      "autessadb.trigger.delete",
      "autessadb.trigger.disable",
      "autessadb.trigger.enable",
      "autessadb.trigger.get",
      "autessadb.trigger.history",
      "autessadb.trigger.update",
      "autodocs.createAgent",
      "autodocs.createWorkflow",
      "autodocs.delete",
      "autodocs.generate",
      "autodocs.get",
      "autodocs.list",
      "autodocs.publish",
      "autodocs.save",
      "billing.account",
      "billing.address",
      "billing.billExplained",
      "billing.budget",
      "billing.invoicePreview",
      "billing.invoices",
      "billing.paymentConfig",
      "billing.plan",
      "billing.setAddress",
      "billing.sources",
      "billing.task",
      "billing.tasks",
      "billing.usageSummary",
      "browserLogins.delete",
      "browserLogins.list",
      "browserWorkflows.delete",
      "browserWorkflows.list",
      "browserWorkflows.run",
      "browserWorkflows.runStatus",
      "browserWorkflows.steps",
      "company.create",
      "company.invite",
      "company.members",
      "company.removeMember",
      "company.roles",
      "company.setMemberRoles",
      "company.speechVocabularyGet",
      "company.speechVocabularyUpdate",
      "company.teams.addLead",
      "company.teams.addMember",
      "company.teams.create",
      "company.teams.delete",
      "company.teams.list",
      "company.teams.members",
      "company.teams.removeLead",
      "company.teams.removeMember",
      "company.teams.update",
      "company.update",
      "company.usageStatus",
      "connectors.acumatica.all",
      "connectors.acumatica.apiVersions",
      "connectors.acumatica.delete",
      "connectors.acumatica.get",
      "connectors.acumatica.getSharingDetails",
      "connectors.acumatica.share",
      "connectors.acumatica.update",
      "connectors.beehiiv.all",
      "connectors.beehiiv.create",
      "connectors.beehiiv.delete",
      "connectors.beehiiv.get",
      "connectors.beehiiv.testConnection",
      "connectors.beehiiv.update",
      "connectors.bluesky.all",
      "connectors.bluesky.delete",
      "connectors.bluesky.get",
      "connectors.bluesky.getSharingDetails",
      "connectors.bluesky.share",
      "connectors.bluesky.update",
      "connectors.box.all",
      "connectors.box.delete",
      "connectors.box.get",
      "connectors.box.getSharingDetails",
      "connectors.box.share",
      "connectors.box.syncFolders",
      "connectors.box.update",
      "connectors.box.updateAvailableFolders",
      "connectors.box.viewAvailableFolders",
      "connectors.customApi.all",
      "connectors.customApi.connect",
      "connectors.customApi.delete",
      "connectors.customApi.get",
      "connectors.customApi.getSharingDetails",
      "connectors.customApi.reconnect",
      "connectors.customApi.request",
      "connectors.customApi.setAccess",
      "connectors.customApi.setupCreate",
      "connectors.customApi.setupDelete",
      "connectors.customApi.setupGet",
      "connectors.customApi.setupList",
      "connectors.customApi.setupUpdate",
      "connectors.customApi.share",
      "connectors.customApi.transferOwnership",
      "connectors.customApi.update",
      "connectors.facebook.all",
      "connectors.facebook.delete",
      "connectors.facebook.get",
      "connectors.facebook.getSharingDetails",
      "connectors.facebook.share",
      "connectors.facebook.update",
      "connectors.ghost.all",
      "connectors.ghost.delete",
      "connectors.ghost.get",
      "connectors.ghost.getSharingDetails",
      "connectors.ghost.share",
      "connectors.ghost.testConnection",
      "connectors.ghost.update",
      "connectors.gmail.all",
      "connectors.gmail.delete",
      "connectors.gmail.get",
      "connectors.gmail.getSharingDetails",
      "connectors.gmail.share",
      "connectors.gmail.update",
      "connectors.gmail.updateAvailableLabels",
      "connectors.gmail.viewAvailableLabels",
      "connectors.googleAnalytics.all",
      "connectors.googleAnalytics.bigqueryDatasets",
      "connectors.googleAnalytics.bigqueryProjects",
      "connectors.googleAnalytics.bigqueryTables",
      "connectors.googleAnalytics.delete",
      "connectors.googleAnalytics.get",
      "connectors.googleAnalytics.share",
      "connectors.googleAnalytics.update",
      "connectors.googleCalendar.all",
      "connectors.googleCalendar.delete",
      "connectors.googleCalendar.get",
      "connectors.googleCalendar.getSharingDetails",
      "connectors.googleCalendar.share",
      "connectors.googleCalendar.syncCalendars",
      "connectors.googleCalendar.update",
      "connectors.googleCalendar.updateAvailableCalendars",
      "connectors.googleCalendar.viewAvailableCalendars",
      "connectors.instagram.all",
      "connectors.instagram.delete",
      "connectors.instagram.get",
      "connectors.instagram.getSharingDetails",
      "connectors.instagram.share",
      "connectors.instagram.update",
      "connectors.linkedin.all",
      "connectors.linkedin.delete",
      "connectors.linkedin.get",
      "connectors.linkedin.getSharingDetails",
      "connectors.linkedin.share",
      "connectors.linkedin.update",
      "connectors.mailchimp.all",
      "connectors.mailchimp.delete",
      "connectors.mailchimp.get",
      "connectors.mailchimp.getSharingDetails",
      "connectors.mailchimp.share",
      "connectors.mailchimp.update",
      "connectors.notion.all",
      "connectors.notion.delete",
      "connectors.notion.get",
      "connectors.notion.getSharingDetails",
      "connectors.notion.lookupDatabaseSchema",
      "connectors.notion.lookupDatabases",
      "connectors.notion.lookupPages",
      "connectors.notion.share",
      "connectors.notion.update",
      "connectors.outlook.all",
      "connectors.outlook.delete",
      "connectors.outlook.get",
      "connectors.outlook.getSharingDetails",
      "connectors.outlook.listFolders",
      "connectors.outlook.share",
      "connectors.outlook.update",
      "connectors.outlookCalendar.all",
      "connectors.outlookCalendar.delete",
      "connectors.outlookCalendar.get",
      "connectors.outlookCalendar.getSharingDetails",
      "connectors.outlookCalendar.listCalendars",
      "connectors.outlookCalendar.share",
      "connectors.outlookCalendar.update",
      "connectors.quickbooks.all",
      "connectors.quickbooks.delete",
      "connectors.quickbooks.get",
      "connectors.quickbooks.getSharingDetails",
      "connectors.quickbooks.revokeAccess",
      "connectors.quickbooks.share",
      "connectors.quickbooks.update",
      "connectors.slack.all",
      "connectors.slack.bots.all",
      "connectors.slack.bots.create",
      "connectors.slack.bots.delete",
      "connectors.slack.bots.get",
      "connectors.slack.bots.targets",
      "connectors.slack.bots.update",
      "connectors.slack.delete",
      "connectors.slack.get",
      "connectors.slack.getSharingDetails",
      "connectors.slack.share",
      "connectors.slack.update",
      "connectors.threads.all",
      "connectors.threads.delete",
      "connectors.threads.get",
      "connectors.threads.getSharingDetails",
      "connectors.threads.share",
      "connectors.threads.update",
      "connectors.tiktok.all",
      "connectors.tiktok.delete",
      "connectors.tiktok.get",
      "connectors.tiktok.update",
      "connectors.twitter.all",
      "connectors.twitter.delete",
      "connectors.twitter.get",
      "connectors.twitter.getSharingDetails",
      "connectors.twitter.share",
      "connectors.twitter.update",
      "connectors.youtube.all",
      "connectors.youtube.delete",
      "connectors.youtube.get",
      "connectors.youtube.update",
      "connectors.zohocrm.all",
      "connectors.zohocrm.delete",
      "connectors.zohocrm.get",
      "connectors.zohocrm.getSharingDetails",
      "connectors.zohocrm.share",
      "connectors.zohocrm.update",
      "conversationSync.all",
      "conversationSync.create",
      "conversationSync.delete",
      "conversationSync.get",
      "conversationSync.update",
      "customWebhooks.create",
      "customWebhooks.delete",
      "customWebhooks.get",
      "customWebhooks.getAll",
      "customWebhooks.getExecutionHistory",
      "customWebhooks.refreshApiKey",
      "customWebhooks.replay",
      "customWebhooks.test",
      "customWebhooks.update",
      "eSignature.companyMembers",
      "eSignature.contacts",
      "eSignature.envelopeDirectLinks",
      "eSignature.envelopeDownload",
      "eSignature.envelopeGet",
      "eSignature.envelopeList",
      "eSignature.envelopeView",
      "eSignature.folderAddEnvelopes",
      "eSignature.folderCreate",
      "eSignature.folderGet",
      "eSignature.folderList",
      "eSignature.folderRemoveEnvelopes",
      "eSignature.inboxList",
      "eSignature.templateGet",
      "eSignature.templateList",
      "evaluations.grade",
      "evaluations.itemsGet",
      "evaluations.jobsCreate",
      "evaluations.jobsGet",
      "evaluations.jobsItems",
      "evaluations.jobsList",
      "evidence.delete",
      "evidence.get",
      "evidence.list",
      "evidence.seal",
      "evidence.verify",
      "managers.conversation",
      "managers.conversations",
      "managers.create",
      "managers.delete",
      "managers.generateAudioUploadLink",
      "managers.generateFileUploadLink",
      "managers.generateImageUploadLink",
      "managers.get",
      "managers.getAll",
      "managers.getSharingDetails",
      "managers.publish",
      "managers.rollback",
      "managers.share",
      "managers.statistics",
      "managers.submitEvaluation",
      "managers.update",
      "managers.versions",
      "marketplace.checkUpgrade",
      "marketplace.createTemplateFromManifest",
      "marketplace.createVersion",
      "marketplace.getManifest",
      "marketplace.getTemplate",
      "marketplace.listCategories",
      "marketplace.listFeatured",
      "marketplace.listInstallations",
      "marketplace.listMyTemplates",
      "marketplace.listTemplates",
      "marketplace.publishOptions",
      "marketplace.publishToCompany",
      "marketplace.submitForReview",
      "marketplace.updateTemplate",
      "marketplace.upgradeInstallation",
      "marketplace.upgradeStatus",
      "marketplace.uploadListingImage",
      "mcp.serverCreate",
      "mcp.serverDelete",
      "mcp.serverGet",
      "mcp.serverListPrompts",
      "mcp.serverListResources",
      "mcp.serverListTools",
      "mcp.serverTestConnection",
      "mcp.serverUpdate",
      "mcp.serversList",
      "meetings.botsGet",
      "meetings.botsHealth",
      "meetings.botsInboundActivity",
      "meetings.botsList",
      "meetings.botsNameAvailable",
      "meetings.botsPermissions",
      "meetings.botsSharePreview",
      "meetings.botsUpcomingMeetings",
      "meetings.recordingsGet",
      "meetings.recordingsList",
      "models.catalog",
      "models.disable",
      "models.enable",
      "models.enabled",
      "models.infer",
      "models.job",
      "payments.agentCards.addFunds",
      "payments.agentCards.archiveVendor",
      "payments.agentCards.cancelRequest",
      "payments.agentCards.closeCard",
      "payments.agentCards.decideRequest",
      "payments.agentCards.freezeCard",
      "payments.agentCards.getAccount",
      "payments.agentCards.getRequest",
      "payments.agentCards.getRules",
      "payments.agentCards.listCards",
      "payments.agentCards.listRequests",
      "payments.agentCards.listTransactions",
      "payments.agentCards.listVendors",
      "payments.agentCards.saveCard",
      "payments.agentCards.saveRules",
      "payments.agentCards.setAutoTopup",
      "payments.agentCards.withdraw",
      "payments.archiveCustomer",
      "payments.archivePlan",
      "payments.cancelSubscription",
      "payments.cancelSubscriptionAtPeriodEnd",
      "payments.changeSubscriptionPlan",
      "payments.completeTaxSetup",
      "payments.createCustomer",
      "payments.createInvoice",
      "payments.createInvoiceTemplate",
      "payments.createLogoUpload",
      "payments.createPlan",
      "payments.createRecurringInvoice",
      "payments.createTaxRegistration",
      "payments.deleteInvoiceTemplate",
      "payments.endRecurringInvoice",
      "payments.getAccount",
      "payments.getCustomer",
      "payments.getInvoice",
      "payments.getInvoiceLink",
      "payments.getInvoiceTemplate",
      "payments.getPlan",
      "payments.getRecurringInvoice",
      "payments.getSetupStatus",
      "payments.getStatus",
      "payments.getSubscription",
      "payments.getTaxSuggestion",
      "payments.getTaxSummary",
      "payments.listBankAccounts",
      "payments.listCustomers",
      "payments.listInvoiceTemplates",
      "payments.listInvoices",
      "payments.listPlans",
      "payments.listRecurringInvoices",
      "payments.listSubscriptions",
      "payments.listTaxRegistrations",
      "payments.listTransactions",
      "payments.pauseRecurringInvoice",
      "payments.previewInvoice",
      "payments.previewRecurringInvoice",
      "payments.previewSubscriptionPlanChange",
      "payments.recordInvoicePayment",
      "payments.resendInvoice",
      "payments.resumeRecurringInvoice",
      "payments.resumeSubscription",
      "payments.searchCustomers",
      "payments.sendInvoice",
      "payments.sendSubscriptionLink",
      "payments.setInvoiceReminders",
      "payments.setPayoutSchedule",
      "payments.startInvoicePayment",
      "payments.startSetup",
      "payments.updateBranding",
      "payments.updateBusinessProfile",
      "payments.updateCustomer",
      "payments.updateInvoice",
      "payments.updateInvoiceTemplate",
      "payments.updatePlan",
      "payments.updateRecurringInvoice",
      "payments.voidInvoice",
      "phoneNumbers.audioUploadLink",
      "phoneNumbers.callGet",
      "phoneNumbers.callListen",
      "phoneNumbers.callsList",
      "phoneNumbers.configGet",
      "phoneNumbers.configsList",
      "phoneNumbers.configureRouting",
      "phoneNumbers.hostedList",
      "phoneNumbers.hostedStatus",
      "phoneNumbers.placeCall",
      "phoneNumbers.purchaseNumber",
      "phoneNumbers.searchNumbers",
      "phoneNumbers.setAutomation",
      "phoneNumbers.smsAttachNumber",
      "phoneNumbers.smsDetachNumber",
      "phoneNumbers.smsMessagesList",
      "phoneNumbers.smsRegistrationGet",
      "phoneNumbers.smsSend",
      "phoneNumbers.smsThreadGet",
      "phoneNumbers.smsThreadsList",
      "phoneNumbers.updateCallFlow",
      "phoneNumbers.updateCallSettings",
      "phoneNumbers.updateTextFlow",
      "phoneNumbers.voiceOptions",
      "phoneReminders.create",
      "phoneReminders.delete",
      "phoneReminders.get",
      "phoneReminders.list",
      "phoneReminders.scanNow",
      "phoneReminders.updateCalendars",
      "phoneReminders.updateSettings",
      "qrCodes.create",
      "qrCodes.delete",
      "qrCodes.get",
      "qrCodes.list",
      "qrCodes.setShareLevel",
      "qrCodes.share",
      "qrCodes.shares",
      "qrCodes.stats",
      "qrCodes.unshare",
      "qrCodes.update",
      "resourceBundles.exportBundle",
      "resourceBundles.listAppVersions",
      "resourceBundles.listSelectable",
      "resourceBundles.previewExport",
      "sandbox.policiesCreate",
      "sandbox.policiesDelete",
      "sandbox.policiesList",
      "sandbox.policiesUpdate",
      "sandbox.runsCaseGet",
      "sandbox.runsDelete",
      "sandbox.runsGet",
      "sandbox.runsList",
      "sandbox.runsStart",
      "sandbox.testSetsCreate",
      "sandbox.testSetsDelete",
      "sandbox.testSetsGet",
      "sandbox.testSetsList",
      "sandbox.testSetsUpdate",
      "scheduledEvents.all",
      "scheduledEvents.create",
      "scheduledEvents.delete",
      "scheduledEvents.get",
      "scheduledEvents.getSharingDetails",
      "scheduledEvents.history",
      "scheduledEvents.share",
      "scheduledEvents.toggle",
      "scheduledEvents.update",
      "secrets.allowResource",
      "secrets.audit",
      "secrets.create",
      "secrets.delete",
      "secrets.get",
      "secrets.list",
      "secrets.revealApprove",
      "secrets.revealCancel",
      "secrets.revealDeny",
      "secrets.revealRequest",
      "secrets.revealRequests",
      "secrets.rotate",
      "secrets.seal",
      "secrets.update",
      "sharing.apply",
      "sharing.bulkGet",
      "sharing.companyReport",
      "sharing.get",
      "sharing.plan",
      "sharing.searchPrincipals",
      "syntheticData.append",
      "syntheticData.approve",
      "syntheticData.cancel",
      "syntheticData.create",
      "syntheticData.discard",
      "syntheticData.excludeRows",
      "syntheticData.export",
      "syntheticData.generate",
      "syntheticData.get",
      "syntheticData.list",
      "syntheticData.preview",
      "syntheticData.proposeSchema",
      "syntheticData.regenerateBatch",
      "tools.all",
      "tools.create",
      "tools.createFromMcp",
      "tools.delete",
      "tools.execute",
      "tools.get",
      "tools.getSharingDetails",
      "tools.history.detail",
      "tools.history.list",
      "tools.publish",
      "tools.rollback",
      "tools.share",
      "tools.update",
      "tools.versions",
      "triggerHistory.detail",
      "triggerHistory.list",
      "user.role",
      "voice.voiceModelsList",
      "voice.voicesList",
      "workqueues.cancelGroup",
      "workqueues.create",
      "workqueues.enqueue",
      "workqueues.get",
      "workqueues.itemsGet",
      "workqueues.itemsList",
      "workqueues.list",
      "workqueues.pause",
      "workqueues.progress",
      "workqueues.resume",
      "workqueues.retryDead",
      "workqueues.update"
    ]
  };

  // src/harness/core/sdk-names.ts
  var SDK_METHODS = new Set(sdk_methods_default.methods);
  var BRANCHES = new Set(
    sdk_methods_default.methods.flatMap((m) => {
      const parts = m.split(".");
      return parts.slice(1).map((_, i) => parts.slice(0, i + 1).join("."));
    })
  );
  var SDK_SOURCE = sdk_methods_default.source;
  function isSdkMethod(path) {
    return SDK_METHODS.has(path);
  }
  function isSdkBranch(path) {
    return BRANCHES.has(path);
  }
  function editDistance(a, b) {
    const prev = Array.from({ length: b.length + 1 }, (_, i) => i);
    for (let i = 1; i <= a.length; i++) {
      let diag = prev[0];
      prev[0] = i;
      for (let j = 1; j <= b.length; j++) {
        const up = prev[j];
        prev[j] = Math.min(up + 1, prev[j - 1] + 1, diag + (a[i - 1] === b[j - 1] ? 0 : 1));
        diag = up;
      }
    }
    return prev[b.length];
  }
  var words = (s) => s.replace(/([a-z0-9])([A-Z])/g, "$1 $2").toLowerCase().split(/[^a-z0-9]+/).filter(Boolean).map((w) => w.replace(/s$/, ""));
  function segmentScore(a, b) {
    const x = a.toLowerCase();
    const y = b.toLowerCase();
    if (x === y) return 3;
    if (x.length >= 3 && y.includes(x) || y.length >= 3 && x.includes(y)) return 2;
    if (editDistance(x, y) <= Math.max(1, Math.floor(Math.min(x.length, y.length) / 4))) return 2;
    const wa = words(a);
    return words(b).some((w) => wa.includes(w)) ? 1 : 0;
  }
  function overlap(want, have) {
    const free = [...have];
    let total = 0;
    for (const w of want) {
      let best = -1;
      let at = -1;
      free.forEach((h, i) => {
        const s = segmentScore(w, h);
        if (s > best) [best, at] = [s, i];
      });
      if (best > 0) {
        total += best;
        free.splice(at, 1);
      }
    }
    return total;
  }
  function suggestSdkMethod(path) {
    const parts = path.split(".").filter(Boolean);
    if (!parts.length) return null;
    const method = parts[parts.length - 1];
    const prefix = parts.slice(0, -1);
    let best = null;
    for (const name of SDK_METHODS) {
      const cand = name.split(".");
      const m = cand[cand.length - 1];
      const methodScore = m === method ? 6 : m.toLowerCase() === method.toLowerCase() || editDistance(m.toLowerCase(), method.toLowerCase()) <= 2 ? 3 : 0;
      const inside = isSdkBranch(path) && name.startsWith(`${path}.`) ? 4 : 0;
      if (!methodScore && !inside) continue;
      const shared = overlap(prefix, cand.slice(0, -1));
      if (prefix.length && !shared && !inside) continue;
      let lead = 0;
      while (lead < parts.length && lead < cand.length && parts[lead] === cand[lead]) lead++;
      const score = methodScore + inside + shared + lead * 0.5 - Math.abs(cand.length - parts.length) * 0.25;
      if (!best || score > best.score || score === best.score && name < best.name) best = { name, score };
    }
    return best && best.score >= 6 ? best.name : null;
  }
  function unknownSdkMessage(path) {
    const suggestion = suggestSdkMethod(path);
    return `autessa.${path} isn't available in Autessa scripts.${suggestion ? ` Did you mean autessa.${suggestion}?` : ""}`;
  }
  function codeOnly(src) {
    const out = src.split("");
    const blank = (from, to) => {
      for (let k = from; k < to; k++) if (out[k] !== "\n") out[k] = " ";
    };
    const braces = [];
    let depth = 0;
    let i = 0;
    let prev = "";
    const template = (start) => {
      let j = start;
      while (j < src.length && src[j] !== "`") {
        if (src[j] === "\\") j += 2;
        else if (src[j] === "$" && src[j + 1] === "{") {
          blank(start, j);
          braces.push(depth);
          depth++;
          return j + 2;
        } else j++;
      }
      blank(start, j);
      return j + 1;
    };
    while (i < src.length) {
      const c = src[i];
      const n = src[i + 1];
      if (c === "/" && n === "/") {
        const end = src.indexOf("\n", i);
        blank(i, end < 0 ? src.length : end);
        i = end < 0 ? src.length : end;
      } else if (c === "/" && n === "*") {
        const end = src.indexOf("*/", i + 2);
        blank(i, end < 0 ? src.length : end + 2);
        i = end < 0 ? src.length : end + 2;
      } else if (c === "'" || c === '"') {
        let j = i + 1;
        while (j < src.length && src[j] !== c && src[j] !== "\n") j += src[j] === "\\" ? 2 : 1;
        blank(i + 1, j);
        i = j + 1;
        prev = c;
      } else if (c === "`") {
        i = template(i + 1);
        prev = "`";
      } else if (c === "}" && braces.length && braces[braces.length - 1] === depth - 1) {
        braces.pop();
        depth--;
        i = template(i + 1);
        prev = "`";
      } else if (c === "/" && (prev === "" || "(,=:[!&|?{};+-*%<>~^".includes(prev) || /\b(return|typeof|case|in|of)\s*$/.test(src.slice(Math.max(0, i - 8), i)))) {
        let j = i + 1;
        let cls = false;
        while (j < src.length && src[j] !== "\n" && (cls || src[j] !== "/")) {
          if (src[j] === "\\") j++;
          else if (src[j] === "[") cls = true;
          else if (src[j] === "]") cls = false;
          j++;
        }
        blank(i + 1, j);
        i = j + 1;
        prev = "/";
      } else {
        if (c === "{") depth++;
        else if (c === "}") depth--;
        if (!/\s/.test(c)) prev = c;
        i++;
      }
    }
    return out.join("");
  }
  var USE = /(?<![\w$.])autessa((?:\s*\.\s*[A-Za-z_$][\w$]*)+)(\s*\[\s*(?:(['"])([^'"\n]*)\3|[^\]]*)\s*\])?(\s*\()?/g;
  function findUnknownSdkUses(source) {
    const code = codeOnly(source);
    const found = [];
    for (const m of code.matchAll(USE)) {
      const dotted = m[1].replace(/\s+/g, "").slice(1);
      const bracket = m[2];
      const key = bracket && m[3] ? /\[\s*['"]([^'"\n]*)['"]/.exec(source.slice(m.index + m[0].indexOf(bracket), m.index + m[0].length))?.[1] : void 0;
      const called = m[5] !== void 0;
      let path = dotted;
      let ok;
      if (bracket && key !== void 0) {
        path = `${dotted}.${key}`;
        ok = called ? isSdkMethod(path) : isSdkMethod(path) || isSdkBranch(path);
      } else if (bracket) {
        ok = isSdkBranch(dotted);
      } else if (called) {
        ok = isSdkMethod(dotted);
      } else {
        ok = knownReference(dotted);
      }
      if (ok) continue;
      const line = source.slice(0, m.index).split("\n").length;
      const message = bracket && key === void 0 ? `autessa.${dotted}[...] isn't available in Autessa scripts: autessa.${dotted} is not a namespace.${suggestBranch(dotted)}` : unknownSdkMessage(path);
      found.push({ path: bracket && key === void 0 ? dotted : path, line, message });
    }
    return found;
  }
  function knownReference(dotted) {
    const parts = dotted.split(".");
    for (let i = 1; i <= parts.length; i++) {
      const prefix = parts.slice(0, i).join(".");
      if (isSdkMethod(prefix)) return true;
      if (!isSdkBranch(prefix)) return false;
    }
    return true;
  }
  function suggestBranch(path) {
    const parts = path.split(".");
    let best = null;
    for (const b of BRANCHES) {
      const cand = b.split(".");
      const score = overlap(parts, cand) - Math.abs(cand.length - parts.length) * 0.25;
      if (score >= 3 && (!best || score > best.score || score === best.score && b < best.name)) best = { name: b, score };
    }
    return best ? ` Did you mean autessa.${best.name}?` : "";
  }
  function sdkStubProblem(path) {
    if (path === void 0 || path === null) return null;
    const p = String(path);
    if (p.startsWith("poweruser.") || isSdkMethod(p)) return null;
    if (p.startsWith("autessa.") && isSdkMethod(p.slice(8))) return `An sdk stub names "${p}". Name the method without "autessa.": ${p.slice(8)}.`;
    const suggestion = suggestSdkMethod(p);
    return `An sdk stub names autessa.${p}, which isn't available in Autessa scripts, so a test using it can't pass in Autessa.${suggestion ? ` Did you mean autessa.${suggestion}?` : ""}`;
  }

  // src/harness/core/agent.ts
  var MODEL_TURN_PATH = "/clients/agents/model-turn";
  var NO_MODEL_ACCESS = `Running on Autessa's models needs a key: set AUTESSA_API_KEY to a developer key made by a company admin (the free key from https://builder.autessa.com/get-api-key, if you signed up yourself) or an API key with "Run agents locally", or use the stage's deploy key with "Run agents locally". Use --stub to run with stubbed replies.`;
  function needsDeployedAgent(stage) {
    return `This agent uses features that run only in Autessa. Run it with --stage ${stage || "<name>"} to chat with it in that stage's tenant.`;
  }
  var DEFAULT_MAX_ITERATIONS = 30;
  var MODEL_NAMES = { SMALL_INSTRUCTION_FOLLOWING: "small", BIG_INSTRUCTION_FOLLOWING: "large" };
  var TOOL_NAME = /^[A-Za-z0-9_-]{1,64}$/;
  function errorText(body) {
    if (!body || typeof body !== "object") return typeof body === "string" && body ? body : "";
    const e = body.error;
    if (e && typeof e === "object" && e.message) return String(e.message);
    if (typeof e === "string") return e;
    if (body.errorMessage) return String(body.errorMessage);
    if (Array.isArray(body.errors) && body.errors.length) return body.errors.map(String).join("; ");
    return typeof body.message === "string" ? body.message : "";
  }
  function errorCode(body) {
    if (!body || typeof body !== "object") return "";
    const e = body.error;
    return String((e && typeof e === "object" ? e.code : void 0) ?? body.code ?? body.errorCode ?? "");
  }
  function modelTurnFailure(a, stage) {
    const s = a.status;
    if (s >= 200 && s < 300) return null;
    if (errorCode(a.body).toUpperCase() === "NEEDS_DEPLOYED_AGENT") return { error: needsDeployedAgent(stage), category: "NEEDS_DEPLOYED_AGENT" };
    const detail = errorText(a.body);
    if (s === 0) return { error: `Could not reach Autessa${detail ? `: ${detail}` : "."}`, category: "CONNECTION_ERROR" };
    if (s === 401) return { error: 'Autessa refused the key (401). Set AUTESSA_API_KEY to a developer key made by a company admin or an API key with "Run agents locally" (Settings > API keys), or use --stub.', category: "AUTH_ERROR" };
    if (s === 403) return { error: `This key can't run model turns (403). Use a developer key made by a company admin, or ask a company admin to give this key "Run agents locally" in Settings (deploy keys too).`, category: "PERMISSION_ERROR" };
    if (s === 402) return { error: "This account is out of credit. Add credit to the account, then try again.", category: "BUDGET_EXCEEDED" };
    if (s === 429) return { error: `Too many model turns for this key (429)${detail ? `: ${detail}` : ""}. Wait a moment, then try again.`, category: "RATE_LIMITED" };
    return { error: `The model turn failed (${s})${detail ? `: ${detail}` : "."}`, category: "MODEL_TURN_FAILED" };
  }
  var AgentRunner = class {
    constructor(backend) {
      __publicField(this, "backend", backend);
      __publicField(this, "conversations", /* @__PURE__ */ new Map());
      __publicField(this, "seq", 0);
    }
    reset() {
      this.conversations.clear();
      this.seq = 0;
    }
    /** What the agent sends with each model turn. */
    info(agentName) {
      const a = this.backend.agent(agentName);
      const s = a.settings ?? {};
      const raw = s.model ?? s.customModel?.modelId;
      const model = raw === void 0 || raw === null ? "small" : MODEL_NAMES[String(raw)] ?? String(raw);
      const max = Number(s.maxIterations);
      return {
        logicalId: a.logicalId,
        name: a.name,
        instructions: String(s.agentInstructions ?? s.instructions ?? ""),
        model,
        maxIterations: Number.isInteger(max) && max > 0 ? max : DEFAULT_MAX_ITERATIONS,
        tools: a.toolRefs.map((ref) => {
          const t = this.backend.tool(ref);
          return { name: TOOL_NAME.test(t.name) ? t.name : t.logicalId, description: t.description, inputSchema: t.inputSchema };
        })
      };
    }
    /** Sends a user message. In `stub` mode the whole turn runs now; in `autessa` mode the step asks for a model turn. */
    start(agentName, message, opts = {}) {
      const info = this.info(agentName);
      const mode = opts.models ?? "stub";
      if (mode !== "stub" && mode !== "autessa") throw new Error(`models must be "stub" or "autessa", not "${String(mode)}".`);
      let c = opts.conversationId ? this.conversations.get(opts.conversationId) : void 0;
      if (c && c.agent !== info.logicalId) throw new Error(`Conversation ${c.id} belongs to agent ${c.agent}.`);
      if (!c) {
        c = {
          id: opts.conversationId ?? `local-conv-${++this.seq}`,
          agent: info.logicalId,
          mode,
          messages: [],
          turns: 0,
          maxIterations: info.maxIterations,
          as: opts.as
        };
        this.conversations.set(c.id, c);
      }
      c.mode = mode;
      c.turns = 0;
      if (opts.maxIterations !== void 0) c.maxIterations = opts.maxIterations;
      if (opts.as !== void 0) c.as = opts.as;
      if (opts.appUser !== void 0) c.appUser = opts.appUser;
      c.messages.push({ role: "user", content: message });
      return this.advance(c, [], []);
    }
    /** Passes the answer to the step's `modelTurn` and runs what it asks for. */
    step(conversationId, answer) {
      const c = this.conversations.get(conversationId);
      if (!c) throw new Error(`No conversation ${conversationId}.`);
      const failed = modelTurnFailure(answer, this.backend.firstStage());
      if (failed) return this.finish(c, { content: null, toolCalls: [], stopReason: "error", blocked: false, safeReply: null, error: failed.error, errorCategory: failed.category }, [], []);
      return this.handle(c, this.fromEndpoint(answer.body ?? {}), [], []);
    }
    /** Runs a whole turn in one call. `autessa` mode needs `modelTurn` (or the host's). */
    chat(agentName, message, opts = {}, modelTurn) {
      const call = modelTurn ?? this.backend.hostModelTurn();
      let s = this.start(agentName, message, opts);
      const ran = [...s.toolCalls];
      const logs = [...s.logs];
      while (!s.done) {
        if (!call) {
          const c = this.conversations.get(s.conversationId);
          return this.finish(c, { content: null, toolCalls: [], stopReason: "error", blocked: false, safeReply: null, error: NO_MODEL_ACCESS, errorCategory: "NO_CREDENTIALS" }, ran, logs);
        }
        s = this.step(s.conversationId, call(s.modelTurn));
        ran.push(...s.toolCalls);
        logs.push(...s.logs);
      }
      return { ...s, toolCalls: ran, logs };
    }
    /** The conversation so far. */
    messages(conversationId) {
      return JSON.parse(JSON.stringify(this.conversations.get(conversationId)?.messages ?? []));
    }
    request(c) {
      const info = this.info(c.agent);
      const appUser = c.appUser ? { ...c.appUser.id ? { id: String(c.appUser.id) } : {}, ...c.appUser.email ? { email: String(c.appUser.email) } : {} } : null;
      return {
        agent: JSON.parse(JSON.stringify(this.backend.agent(c.agent).settings ?? {})),
        messages: JSON.parse(JSON.stringify(c.messages)),
        tools: info.tools,
        variables: this.backend.variableValues(),
        ...appUser && Object.keys(appUser).length ? { appUser } : {}
      };
    }
    advance(c, ran, logs) {
      if (c.mode === "autessa") {
        this.backend.recordCall("model", { agent: c.agent, turn: c.turns + 1, mode: "autessa" });
        return this.pending(c, ran, logs);
      }
      return this.handle(c, this.fromStub(c), ran, logs);
    }
    pending(c, ran, logs) {
      return { conversationId: c.id, agent: c.agent, done: false, modelTurn: this.request(c), reply: null, blocked: false, stopReason: null, error: null, errorCategory: null, toolCalls: ran, turns: c.turns, logs };
    }
    finish(c, r, ran, logs) {
      return {
        conversationId: c.id,
        agent: c.agent,
        done: true,
        modelTurn: null,
        reply: r.blocked ? r.safeReply ?? r.content : r.content,
        blocked: r.blocked,
        stopReason: r.stopReason,
        error: r.error,
        errorCategory: r.errorCategory,
        toolCalls: ran,
        turns: c.turns,
        logs
      };
    }
    /** One model reply: finish, or run its tool calls and ask again. */
    handle(c, r, ran, logs) {
      for (; ; ) {
        c.turns++;
        if (r.error) return this.finish(c, { ...r, stopReason: "error" }, ran, logs);
        if (r.blocked) {
          c.messages.push({ role: "assistant", content: r.safeReply ?? r.content });
          return this.finish(c, { ...r, stopReason: "blocked" }, ran, logs);
        }
        if (!r.toolCalls.length) {
          c.messages.push({ role: "assistant", content: r.content });
          return this.finish(c, { ...r, stopReason: r.stopReason ?? "end_turn" }, ran, logs);
        }
        c.messages.push({ role: "assistant", content: r.content, toolCalls: r.toolCalls });
        for (const call of r.toolCalls) {
          const run = this.runTool(c, call, logs);
          ran.push(run);
          c.messages.push({ role: "tool", content: run.ok ? run.result ?? "" : `Error: ${run.error}`, toolCallId: call.id });
        }
        if (c.turns >= c.maxIterations) return this.finish(c, { ...r, stopReason: "max_iterations" }, ran, logs);
        if (c.mode === "autessa") {
          this.backend.recordCall("model", { agent: c.agent, turn: c.turns + 1, mode: "autessa" });
          return this.pending(c, ran, logs);
        }
        r = this.fromStub(c);
      }
    }
    runTool(c, call, logs) {
      const info = this.info(c.agent);
      const agent = this.backend.agent(c.agent);
      const ref = agent.toolRefs.find((t) => {
        const tool = this.backend.tool(t);
        return tool.name === call.name || tool.logicalId === call.name;
      });
      let args2 = call.arguments;
      if (typeof args2 === "string") {
        try {
          args2 = args2.trim() ? JSON.parse(args2) : {};
        } catch {
          args2 = {};
        }
      }
      if (!args2 || typeof args2 !== "object" || Array.isArray(args2)) args2 = {};
      if (!ref) {
        const error = `The agent has no tool named "${call.name}". Its tools: ${info.tools.map((t) => t.name).join(", ") || "none"}.`;
        this.backend.recordCall("tool", { tool: null, name: call.name, inputs: args2, agent: c.agent });
        return { id: call.id, name: call.name, tool: null, arguments: args2, ok: false, result: null, error };
      }
      this.backend.recordCall("tool", { tool: ref, inputs: JSON.parse(JSON.stringify(args2)), agent: c.agent });
      const r = this.backend.run(ref, args2, { ...c.as !== void 0 ? { as: c.as } : {}, environment: { AUTESSA_AGENT_NAME: agent.name } });
      logs.push(...r.logs);
      return { id: call.id, name: call.name, tool: ref, arguments: args2, ok: r.ok, result: r.response, error: r.error };
    }
    toolCallsOf(list) {
      if (!Array.isArray(list)) return [];
      return list.map((t) => ({ id: String(t?.id ?? `call-${++this.seq}`), name: String(t?.name ?? ""), arguments: t?.arguments ?? t?.input ?? {} }));
    }
    fromEndpoint(body) {
      const m = body.message ?? {};
      const content = typeof m.content === "string" ? m.content : null;
      if (body.blocked) {
        return { content, toolCalls: [], stopReason: "blocked", blocked: true, safeReply: typeof body.safeReply === "string" ? body.safeReply : null, error: null, errorCategory: null };
      }
      return { content, toolCalls: this.toolCallsOf(m.toolCalls), stopReason: body.stopReason ?? null, blocked: false, safeReply: null, error: null, errorCategory: null };
    }
    /** A model turn answered by an `agents` stub: text, `{content, toolCalls}`, `{blocked, safeReply}` or `{error}`. */
    fromStub(c) {
      const last = [...c.messages].reverse().find((m) => m.role === "user");
      const request = { agent: c.agent, message: String(last?.content ?? ""), turn: c.turns + 1 };
      this.backend.recordCall("model", { agent: c.agent, turn: c.turns + 1, mode: "stub" });
      const found = this.backend.stubReply("agent", request);
      const base = { content: null, toolCalls: [], stopReason: null, blocked: false, safeReply: null, error: null, errorCategory: null };
      if (!found.found) {
        if (this.backend.lenient) return { ...base, content: `(local reply from ${this.info(c.agent).name}: no model runs here)` };
        this.backend.noteUnstubbed(`agent ${c.agent}: ${String(request.message).slice(0, 80)}`);
        return { ...base, error: `No agent stub matched ${c.agent}. Add one with stubs.agents in the test case or harness.agent(...).`, errorCategory: "NOT_STUBBED" };
      }
      const reply = found.reply;
      if (typeof reply === "string") return { ...base, content: reply };
      if (!reply || typeof reply !== "object") return { ...base, content: JSON.stringify(reply) };
      if (reply.error) return { ...base, error: String(reply.error.message ?? reply.error), errorCategory: String(reply.error.code ?? "AGENT_FAILED") };
      if (reply.blocked) return { ...base, blocked: true, safeReply: typeof reply.safeReply === "string" ? reply.safeReply : null, content: reply.content ?? null };
      const content = reply.content === void 0 || reply.content === null ? null : typeof reply.content === "string" ? reply.content : JSON.stringify(reply.content);
      const toolCalls = this.toolCallsOf(reply.toolCalls);
      return { ...base, content: content ?? (toolCalls.length ? null : JSON.stringify(reply)), toolCalls, stopReason: reply.stopReason ?? null };
    }
  };

  // src/harness/core/bank.ts
  var NETWORKS = /* @__PURE__ */ new Set(["ach", "same-day-ach", "rtp"]);
  var MAX_AMOUNT_CENTS = 9999999999;
  var RECONNECT = /* @__PURE__ */ new Set(["NEEDS_RECONNECT", "NEEDS_REAUTH"]);
  var FIXTURE_KEYS = ["enabled", "connections", "paymentsProvider", "app"];
  var CONNECTION_KEYS = ["connectorId", "name", "institutionName", "status", "owner", "sharedWith", "accounts", "transactions"];
  var SHARING_KEYS = ["company", "users", "teams", "apps"];
  var DEFAULT_OWNER = "owner";
  var BankError = class extends Error {
    constructor(code, message, status, retryable = false) {
      super(message);
      __publicField(this, "code", code);
      __publicField(this, "status", status);
      __publicField(this, "retryable", retryable);
    }
  };
  var badInput = (message) => new BankError("BAD_INPUT", message, 400);
  var notFound = () => new BankError("CONNECTOR_NOT_FOUND", "Bank connection not found, or it isn't shared with the person or app this call runs as.", 404);
  function unknownKeys(o, allowed, where) {
    if (!o || typeof o !== "object" || Array.isArray(o)) throw new Error(`${where} must be an object.`);
    for (const k of Object.keys(o)) if (!allowed.includes(k)) throw new Error(`${where}: unknown key "${k}". Expected one of: ${allowed.join(", ")}.`);
  }
  function stringList(v, where) {
    if (v === void 0) return;
    if (!Array.isArray(v) || v.some((x) => typeof x !== "string" || x === "")) throw new Error(`${where} must be a list of names.`);
  }
  function last4(mask) {
    if (mask === void 0 || mask === null) return null;
    const s = String(mask);
    return s.length <= 4 ? s : s.slice(-4);
  }
  function args(json) {
    if (json === void 0 || json === null || json === "") return {};
    if (typeof json === "object" && !Array.isArray(json)) return json;
    try {
      const o = JSON.parse(String(json));
      if (o && typeof o === "object" && !Array.isArray(o)) return o;
    } catch {
    }
    throw badInput("Arguments must be a JSON object.");
  }
  function wholeNumber(v, key) {
    if (v === void 0 || v === null) return null;
    const n = typeof v === "number" ? v : Number(String(v).trim());
    if (!Number.isInteger(n)) throw badInput(`${key} must be a whole number.`);
    return n;
  }
  var FakeBank = class _FakeBank {
    constructor(now, sha256) {
      __publicField(this, "now", now);
      __publicField(this, "sha256", sha256);
      __publicField(this, "fixture", null);
      __publicField(this, "transfers", []);
      __publicField(this, "events", []);
      __publicField(this, "seq", 0);
    }
    /** Replaces the fake's connections (and forgets transfers). Null turns the fake back to "no banks". */
    load(fixture) {
      this.transfers = [];
      this.events = [];
      this.seq = 0;
      if (fixture === void 0 || fixture === null) {
        this.fixture = null;
        return;
      }
      if (fixture && typeof fixture === "object" && "grants" in fixture) {
        throw new Error("bank.grants: bank connections have no grants. A bank connection is a normal connector: share it with a person, team, app or the company in the connection's sharedWith.");
      }
      unknownKeys(fixture, FIXTURE_KEYS, "bank");
      (fixture.connections ?? []).forEach((c, i) => {
        unknownKeys(c, CONNECTION_KEYS, `bank.connections[${i}]`);
        if (c.connectorId === void 0 || c.connectorId === null || c.connectorId === "") throw new Error(`bank.connections[${i}] needs a connectorId.`);
        for (const a of c.accounts ?? []) if (!a?.accountId) throw new Error(`bank.connections[${i}]: every account needs an accountId.`);
        if (c.owner !== void 0 && (typeof c.owner !== "string" || c.owner === "")) throw new Error(`bank.connections[${i}].owner must be a user id or email.`);
        if (c.sharedWith !== void 0) {
          unknownKeys(c.sharedWith, SHARING_KEYS, `bank.connections[${i}].sharedWith`);
          if (c.sharedWith.company !== void 0 && typeof c.sharedWith.company !== "boolean") throw new Error(`bank.connections[${i}].sharedWith.company must be true or false.`);
          for (const k of ["users", "teams", "apps"]) stringList(c.sharedWith[k], `bank.connections[${i}].sharedWith.${k}`);
        }
      });
      const provider = fixture.paymentsProvider ?? "NACHA";
      if (!["NACHA", "MOOV", "DWOLLA", "NONE"].includes(provider)) throw new Error("bank.paymentsProvider must be NACHA, MOOV, DWOLLA or NONE.");
      this.fixture = JSON.parse(JSON.stringify(fixture));
    }
    /** The app visitors arrive through, when the fixture names one. */
    appName() {
      return this.fixture?.app;
    }
    // ---------------------------------------------------------------- Script helpers: bank.* and payments.*
    /** `bank.<method>` / `payments.<method>` from a tool run. Answers the platform's JSON text, never throws a BankError. */
    script(helper, method, a, caller) {
      try {
        const data = helper === "bank" ? this.bankHelper(method, a, caller) : this.paymentsHelper(method, a, caller);
        return JSON.stringify({ success: true, data });
      } catch (e) {
        if (!(e instanceof BankError)) throw e;
        return JSON.stringify({ success: false, code: e.code, error: e.message, retryable: e.retryable });
      }
    }
    /** Whether the helper has this method (an unknown one is a TypeError in the script, as on the platform). */
    static has(helper, method) {
      const methods = {
        bank: ["accounts", "balances", "transactionsSync", "identityMatch", "authNumbers"],
        payments: ["authorize", "debit", "credit", "status", "events", "nachaFile"]
      };
      return (methods[helper] ?? []).includes(method);
    }
    /**
     * `connector.listConnectors()` when the fake holds a bank fixture: the bank connections the caller may use, in the
     * platform's shape. (The fake holds only bank connections; stub the call to list others.) Null without a fixture.
     */
    listConnectors(caller) {
      if (!this.fixture) return null;
      const usable = (this.fixture.connections ?? []).filter((c) => this.mayUse(caller, c));
      return JSON.stringify({
        success: true,
        connectors: usable.map((c) => ({
          connectorId: String(c.connectorId),
          connectorSqid: String(c.connectorId),
          legacyConnectorId: c.connectorId,
          connectorName: c.name ?? c.institutionName ?? "Bank account",
          connectorType: "PLAID_BANK",
          isActive: true
        }))
      });
    }
    bankHelper(method, a, caller) {
      const id = this.connectorIdOf(a[0]);
      switch (method) {
        case "accounts":
          return this.accounts(caller, id);
        case "balances": {
          const o = args(a[1]);
          return this.balances(caller, id, Array.isArray(o.accountIds) ? o.accountIds.map(String) : null);
        }
        case "transactionsSync": {
          const o = args(a[1]);
          return this.transactionsSync(caller, id, o.cursor ?? null, wholeNumber(o.count, "count"));
        }
        case "identityMatch":
          return this.identityMatch(caller, id, args(a[1]));
        case "authNumbers":
          return this.authNumbers(caller, id, a[1] === void 0 || a[1] === null ? null : String(a[1]));
        default:
          throw new Error(`bank.${method} isn't a bank helper method.`);
      }
    }
    paymentsHelper(method, a, caller) {
      switch (method) {
        case "authorize": {
          const o = args(a[0]);
          const direction = String(o.direction ?? "").toUpperCase();
          if (direction !== "DEBIT" && direction !== "CREDIT") throw badInput("direction must be DEBIT or CREDIT.");
          return this.move(caller, direction, o, false);
        }
        case "debit":
          return this.move(caller, "DEBIT", args(a[0]), true);
        case "credit":
          return this.move(caller, "CREDIT", args(a[0]), true);
        case "status":
          return this.view(this.readable(caller, a[0] === void 0 || a[0] === null ? null : String(a[0])));
        case "events": {
          const o = args(a[0]);
          return this.transferEvents(caller, wholeNumber(o.afterId, "afterId") ?? 0, wholeNumber(o.limit, "limit") ?? 100);
        }
        case "nachaFile":
          return this.nachaFile(caller, args(a[0]));
        default:
          throw new Error(`payments.${method} isn't a payments helper method.`);
      }
    }
    // ---------------------------------------------------------------- App REST: /autessa_poweruser/...
    /**
     * One `/autessa_poweruser/connectors/bank/*` or `/autessa_poweruser/payments/transfers/*` call, as the request's
     * acting identity. `route` is the path after `/autessa_poweruser/`. Answers the platform's HTTP status and body, or
     * null for a route the platform doesn't have.
     */
    appCall(route, body, caller) {
      const b = body && typeof body === "object" ? body : {};
      const run = (fn) => {
        try {
          return { status: 200, body: { data: fn() } };
        } catch (e) {
          if (!(e instanceof BankError)) throw e;
          return { status: e.status, body: { errors: [e.message], code: e.code, errorCode: e.code, retryable: e.retryable } };
        }
      };
      switch (route) {
        case "connectors/bank/list":
          return run(() => this.list(caller));
        case "connectors/bank/accounts":
          return run(() => this.accounts(caller, this.connectorIdOf(b.connectorId), b.refresh === true || b.refresh === "true"));
        case "connectors/bank/balances":
          return run(() => this.balances(caller, this.connectorIdOf(b.connectorId), this.stringList(b.accountIds, "accountIds")));
        case "connectors/bank/transactions/sync":
          return run(() => this.transactionsSync(caller, this.connectorIdOf(b.connectorId), b.cursor ?? null, wholeNumber(b.count, "count")));
        case "connectors/bank/identity/match":
          return run(() => this.identityMatch(caller, this.connectorIdOf(b.connectorId), b));
        case "payments/transfers/list":
          return run(() => this.transferList(caller, wholeNumber(b.limit, "limit") ?? 50));
        case "payments/transfers/get":
          return run(() => this.view(this.readable(caller, b.transferId === void 0 || b.transferId === null ? null : String(b.transferId))));
        case "payments/transfers/events":
          return run(() => this.transferEvents(caller, wholeNumber(b.afterId, "afterId") ?? 0, wholeNumber(b.limit, "limit") ?? 100));
        default:
          return null;
      }
    }
    /** A connector id: the sqid or the number, as the platform takes both. */
    connectorIdOf(v) {
      if (v === void 0 || v === null || String(v).trim() === "") throw badInput("connectorId is required.");
      return String(v).trim();
    }
    stringList(v, key) {
      if (v === void 0 || v === null) return null;
      if (!Array.isArray(v)) throw badInput(`${key} must be a list.`);
      return v.map(String);
    }
    // ---------------------------------------------------------------- The rule
    requireEnabled() {
      const f = this.fixture;
      if (f && f.enabled === false) throw new BankError("NOT_ENABLED", "Bank accounts aren't available on this deployment.", 403);
      return f ?? {};
    }
    /**
     * The normal connector rule (`connector.getAuth`'s): a person uses what they own or was shared with them, a team
     * they're in, or the company; a visitor with no person uses what was shared with the app or the company; a run
     * with neither uses only what was shared with the company.
     */
    mayUse(caller, c) {
      const s = c.sharedWith ?? {};
      if (s.company === true) return true;
      if (caller.person) {
        const ids = caller.person.ids;
        if (ids.includes(c.owner ?? DEFAULT_OWNER)) return true;
        if ((s.users ?? []).some((u) => ids.includes(u))) return true;
        return (s.teams ?? []).some((t) => caller.person.teams.includes(t));
      }
      return caller.app !== null && (s.apps ?? []).some((a) => caller.app.includes(a));
    }
    /** The connection, if the caller may use it; else CONNECTOR_NOT_FOUND, exactly as for a missing one. */
    use(caller, id) {
      const c = (this.requireEnabled().connections ?? []).find((x) => String(x.connectorId) === id);
      if (!c || !this.mayUse(caller, c)) throw notFound();
      return c;
    }
    /** The bank answered: a connection that needs reconnecting can't reach it. */
    reachable(c) {
      if (RECONNECT.has(String(c.status))) {
        throw new BankError("NEEDS_RECONNECT", "This bank connection needs to be reconnected by its owner on the Connectors tab.", 409);
      }
    }
    account(c, accountId) {
      if (!accountId) throw badInput("accountId is required.");
      const a = (c.accounts ?? []).find((x) => x.accountId === accountId);
      if (!a) throw new BankError("NOT_FOUND", "Account not found on this bank connection.", 404);
      return a;
    }
    static accountView(a) {
      return { accountId: a.accountId, mask: last4(a.mask), name: a.name ?? null, officialName: a.officialName ?? null, type: a.type ?? null, subtype: a.subtype ?? null };
    }
    static sharingLevel(c) {
      const s = c.sharedWith ?? {};
      if (s.company === true) return "COMPANY";
      return (s.users ?? []).length || (s.teams ?? []).length || (s.apps ?? []).length ? "SPECIFIC_MEMBER" : "PRIVATE";
    }
    // ---------------------------------------------------------------- bank
    /** The connections the caller may use, as `/autessa_poweruser/connectors/bank/list` answers them. */
    list(caller) {
      return (this.requireEnabled().connections ?? []).filter((c) => this.mayUse(caller, c)).map((c) => ({
        connectorId: String(c.connectorId),
        name: c.name ?? c.institutionName ?? "Bank account",
        institutionName: c.institutionName ?? null,
        status: RECONNECT.has(String(c.status)) ? "NEEDS_REAUTH" : c.status ?? "HEALTHY",
        lastErrorCode: null,
        linkedAt: null,
        lastSyncAt: null,
        accounts: (c.accounts ?? []).map(_FakeBank.accountView),
        ownerId: c.owner ?? DEFAULT_OWNER,
        sharingLevel: _FakeBank.sharingLevel(c)
      }));
    }
    accounts(caller, connectorId, refresh = false) {
      const c = this.use(caller, connectorId);
      if (refresh) this.reachable(c);
      return (c.accounts ?? []).map(_FakeBank.accountView);
    }
    balances(caller, connectorId, accountIds) {
      const c = this.use(caller, connectorId);
      this.reachable(c);
      const wanted = accountIds && accountIds.length ? accountIds.map((id) => this.account(c, id)) : c.accounts ?? [];
      return wanted.map((a) => ({ accountId: a.accountId, mask: last4(a.mask), currentCents: a.currentCents ?? null, availableCents: a.availableCents ?? null, currency: a.currency ?? "USD" }));
    }
    transactionsSync(caller, connectorId, cursor, count) {
      const c = this.use(caller, connectorId);
      this.reachable(c);
      let start = 0;
      if (cursor !== null && cursor !== void 0 && cursor !== "") {
        const m = /^local-cursor-(\d+)$/.exec(String(cursor));
        if (!m) throw new BankError("CURSOR_RESET", "This cursor is no longer valid. Start again without a cursor.", 409);
        start = Number(m[1]);
      }
      const size = Math.max(1, Math.min(500, count ?? 100));
      const all = c.transactions ?? [];
      const page = all.slice(start, start + size);
      const next = start + page.length;
      return {
        added: page.map((t) => ({
          transactionId: t.transactionId,
          accountId: t.accountId,
          amountCents: t.amountCents,
          currency: t.currency ?? "USD",
          date: t.date,
          authorizedDate: t.authorizedDate ?? null,
          name: t.name ?? null,
          merchantName: t.merchantName ?? null,
          pending: t.pending === true,
          category: t.category ?? null,
          originalDescription: t.originalDescription ?? null,
          accountOwner: t.accountOwner ?? null,
          counterparty: t.counterparty ?? null
        })),
        modified: [],
        removed: [],
        nextCursor: `local-cursor-${next}`,
        hasMore: next < all.length
      };
    }
    identityMatch(caller, connectorId, q) {
      const c = this.use(caller, connectorId);
      this.reachable(c);
      const a = this.account(c, q.accountId === void 0 || q.accountId === null ? null : String(q.accountId));
      if (a.identityScores) return { accountId: a.accountId, scores: { ...a.identityScores } };
      const same2 = (x, y) => String(x ?? "").trim().toLowerCase() === String(y ?? "").trim().toLowerCase() ? 100 : 0;
      const scores = {};
      if (q.legalName != null) scores["legalName"] = same2(q.legalName, a.owner?.legalName);
      if (q.email != null) scores["emailAddress"] = same2(q.email, a.owner?.email);
      if (q.phone != null) scores["phoneNumber"] = same2(String(q.phone).replace(/\D/g, ""), String(a.owner?.phone ?? "").replace(/\D/g, ""));
      return { accountId: a.accountId, scores };
    }
    /** Scripts only (no REST route): the full numbers of one account. */
    authNumbers(caller, connectorId, accountId) {
      const c = this.use(caller, connectorId);
      this.reachable(c);
      const a = this.account(c, accountId);
      return { accountId: a.accountId, mask: last4(a.mask), routingNumber: a.routingNumber ?? null, accountNumber: a.accountNumber ?? null, wireRoutingNumber: a.wireRoutingNumber ?? null };
    }
    // ---------------------------------------------------------------- payments
    move(caller, direction, o, submit) {
      const connectorId = this.connectorIdOf(o.connectorId);
      const c = this.use(caller, connectorId);
      const amount = wholeNumber(o.amountCents, "amountCents");
      if (amount === null) throw badInput("amountCents is required.");
      if (amount <= 0 || amount > MAX_AMOUNT_CENTS) throw badInput("amountCents must be a positive whole number of cents.");
      const key = o.idempotencyKey === void 0 || o.idempotencyKey === null ? "" : String(o.idempotencyKey);
      if (!key.trim() || key.length > 128) throw badInput("idempotencyKey is required (1-128 characters): reuse it to retry safely.");
      const network = o.network === void 0 || o.network === null ? "ach" : String(o.network).trim().toLowerCase();
      if (!NETWORKS.has(network)) throw badInput("network must be ach, same-day-ach or rtp.");
      const description = o.description === void 0 || o.description === null ? null : String(o.description).trim();
      if (description !== null && description.length > 80) throw badInput("description is at most 80 characters.");
      const account = this.account(c, o.accountId === void 0 || o.accountId === null ? null : String(o.accountId));
      let t = this.transfers.find((x) => x.idempotencyKey === key);
      if (t) {
        if (t.direction !== direction || t.amountCents !== amount || t.accountId !== account.accountId || t.connectorId !== connectorId) {
          throw badInput("That idempotencyKey was already used for a different transfer.");
        }
        if (!submit || t.status !== "AUTHORIZED") return this.view(t);
      } else {
        const provider = this.fixture?.paymentsProvider ?? "NACHA";
        if (provider === "NONE") throw new BankError("TRANSFER_NOT_ENABLED", "Payments aren't set up for this company yet.", 409);
        this.reachable(c);
        const now = this.now();
        t = {
          transferId: `pt_local_${++this.seq}`,
          provider,
          direction,
          network,
          amountCents: amount,
          currency: "USD",
          connectorId,
          accountId: account.accountId,
          description,
          status: "AUTHORIZED",
          failureCode: null,
          failureReason: null,
          expectedOn: null,
          createdAt: now,
          updatedAt: now,
          idempotencyKey: key
        };
        if (direction === "DEBIT" && typeof account.availableCents === "number" && amount > account.availableCents) {
          t.status = "DECLINED";
          t.failureCode = "NSF";
          t.failureReason = "Not enough funds in the account.";
        }
        this.transfers.push(t);
        this.event(t, "AUTHORIZATION", null);
        if (t.status === "DECLINED" || !submit) return this.view(t);
      }
      t.status = t.provider === "NACHA" ? "PENDING_FILE" : "PENDING";
      t.updatedAt = this.now();
      this.event(t, "CREATED", null);
      return this.view(t);
    }
    event(t, type, code) {
      this.events.push({ eventId: this.events.length + 1, transferId: t.transferId, type, status: t.status, code, at: this.now() });
    }
    /** A transfer is readable by whoever may use its connection. */
    mayRead(caller, t) {
      const c = (this.fixture?.connections ?? []).find((x) => String(x.connectorId) === t.connectorId);
      return c !== void 0 && this.mayUse(caller, c);
    }
    readable(caller, transferId) {
      this.requireEnabled();
      if (!transferId) throw badInput("transferId is required.");
      const t = this.transfers.find((x) => x.transferId === transferId.trim());
      if (!t || !this.mayRead(caller, t)) throw new BankError("NOT_FOUND", "Transfer not found.", 404);
      return t;
    }
    transferList(caller, limit) {
      this.requireEnabled();
      const newest = [...this.transfers].reverse().filter((t) => this.mayRead(caller, t));
      return newest.slice(0, Math.max(1, Math.min(200, limit))).map((t) => this.view(t));
    }
    transferEvents(caller, afterId, limit) {
      this.requireEnabled();
      const rows = this.events.filter((e) => e.eventId > afterId).slice(0, Math.max(1, Math.min(500, limit)));
      const out = [];
      let last = afterId;
      for (const e of rows) {
        last = e.eventId;
        const t = this.transfers.find((x) => x.transferId === e.transferId);
        if (t && this.mayRead(caller, t)) out.push({ ...e });
      }
      return { events: out, nextAfterId: last };
    }
    nachaFile(caller, o) {
      const connectorId = this.connectorIdOf(o.connectorId);
      this.use(caller, connectorId);
      if (o.effectiveDate != null && !/^\d{4}-\d{2}-\d{2}$/.test(String(o.effectiveDate))) throw badInput("effectiveDate must be YYYY-MM-DD.");
      const pending = this.transfers.filter((t) => t.provider === "NACHA" && t.status === "PENDING_FILE" && t.connectorId === connectorId);
      if (!pending.length) throw badInput("No transfers are waiting for a NACHA file on this connection.");
      const debit = pending.filter((t) => t.direction === "DEBIT").reduce((n, t) => n + t.amountCents, 0);
      const credit = pending.filter((t) => t.direction === "CREDIT").reduce((n, t) => n + t.amountCents, 0);
      const content = [
        `LOCAL NACHA STAND-IN effectiveDate=${String(o.effectiveDate ?? "")} company=${String(o.originator?.companyName ?? "")}`,
        ...pending.map((t) => `${t.direction} ${t.transferId} account=${t.accountId} amountCents=${t.amountCents}`),
        `TOTAL debitCents=${debit} creditCents=${credit} entries=${pending.length}`
      ].join("\n");
      const fileId = `nf_local_${++this.seq}`;
      for (const t of pending) {
        t.status = "IN_FILE";
        t.updatedAt = this.now();
        this.event(t, "STATUS", null);
      }
      return { fileId, content, sha256: this.sha256(content), entryCount: pending.length, totalDebitCents: debit, totalCreditCents: credit, transferIds: pending.map((t) => t.transferId) };
    }
    view(t) {
      return {
        transferId: t.transferId,
        provider: t.provider,
        direction: t.direction,
        network: t.network,
        amountCents: t.amountCents,
        currency: t.currency,
        connectorId: t.connectorId,
        accountId: t.accountId,
        description: t.description,
        status: t.status,
        failureCode: t.failureCode,
        failureReason: t.failureReason,
        expectedOn: t.expectedOn,
        createdAt: t.createdAt,
        updatedAt: t.updatedAt
      };
    }
  };

  // src/harness/core/backend.ts
  var HARNESS_VERSION = "1";
  var DEFAULT_TIME_LIMIT_SECONDS = 60;
  var DEFAULT_CLOCK = "2026-01-15T12:00:00.000Z";
  var COMPANY_ID = "1000";
  var ScriptThrow = class extends Error {
    constructor(message, errorName = "Error") {
      super(message);
      __publicField(this, "errorName", errorName);
    }
  };
  var BASE62 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
  function wholeNumber2(v) {
    return typeof v === "number" && Number.isInteger(v) ? v : null;
  }
  function randomTokenArgs(length, alphabet) {
    const n = wholeNumber2(length);
    if (n === null || n < 1 || n > 1024) throw new ScriptThrow("randomToken length must be a whole number from 1 to 1024.", "IllegalArgumentException");
    if (alphabet === null || alphabet === void 0) return { length: n, alphabet: BASE62 };
    if (typeof alphabet !== "string") throw new ScriptThrow("randomToken alphabet must be a string of 2 to 256 unique characters.", "IllegalArgumentException");
    const chars = Array.from(alphabet);
    if (chars.length < 2 || chars.length > 256 || new Set(chars).size !== chars.length) throw new ScriptThrow("randomToken alphabet must be a string of 2 to 256 unique characters.", "IllegalArgumentException");
    return { length: n, alphabet };
  }
  function randomBytesArgs(n, encoding) {
    const count = wholeNumber2(n);
    if (count === null || count < 1 || count > 4096) throw new ScriptThrow("randomBytes n must be a whole number from 1 to 4096.", "IllegalArgumentException");
    const e = typeof encoding === "string" ? encoding.trim().toLowerCase() : "";
    if (e !== "hex" && e !== "base64" && e !== "base64url") throw new ScriptThrow("randomBytes encoding must be hex, base64 or base64url.", "IllegalArgumentException");
    return { n: count, encoding: e };
  }
  var REF_TOKEN = /\{\{\s*ref:([A-Za-z][A-Za-z0-9_.-]*)\s*\}\}/g;
  var SECRET_TOKEN = /\{\{\s*secret:([A-Za-z][A-Za-z0-9_.-]{0,99})\s*\}\}/g;
  var VAR_TOKEN = /\{\{\s*([A-Za-z_][A-Za-z0-9_.-]*)\s*\}\}/g;
  var ROW_PLACEHOLDER = /^(user|principal)\./;
  var LONE_VAR = /^@@\{([^}:]+)\}$/;
  var ANY_VAR = /@@\{([^}:]+)(?::([^}]*))?\}/g;
  var MAX_DEPTH = 32;
  function fakeId(prefix, logicalId) {
    let h = 2166136261;
    for (let i = 0; i < logicalId.length; i++) {
      h ^= logicalId.charCodeAt(i);
      h = Math.imul(h, 16777619);
    }
    return `${prefix}${(h >>> 0).toString(36)}`;
  }
  function clone(v) {
    return v === void 0 ? v : JSON.parse(JSON.stringify(v));
  }
  function mapStrings(x, f) {
    if (typeof x === "string") return f(x);
    if (Array.isArray(x)) return x.map((v) => mapStrings(v, f));
    if (x && typeof x === "object") {
      const out = {};
      for (const k of Object.keys(x)) out[k] = mapStrings(x[k], f);
      return out;
    }
    return x;
  }
  function plainRow(r) {
    return { id: r.id, ...clone(r.values) };
  }
  function parseJson(text) {
    if (text === null) return null;
    try {
      return JSON.parse(text);
    } catch {
      return null;
    }
  }
  function inputSchemaOf(def) {
    if (def.inputSchema && typeof def.inputSchema === "object") return def.inputSchema;
    const args2 = def.arguments ?? {};
    const properties = {};
    const required = [];
    for (const k of Object.keys(args2)) {
      const a = args2[k] ?? {};
      properties[k] = { ...a.argumentSchema ?? { type: "string" }, ...a.description ? { description: String(a.description) } : {} };
      if (a.isRequired) required.push(k);
    }
    return { type: "object", properties, ...required.length ? { required } : {} };
  }
  function urlMatches(pattern, url) {
    if (!pattern.includes("*")) return pattern === url || url.startsWith(pattern.endsWith("/") ? pattern : `${pattern}?`);
    const re = pattern.replace(/[.+?^${}()|[\]\\]/g, "\\$&").replace(/\*/g, ".*");
    return new RegExp(`^${re}$`).test(url);
  }
  function hostOf(url) {
    const m = /^([A-Za-z][A-Za-z0-9+.-]*):\/\/(?:[^/?#@]*@)?(\[[^\]]*\]|[^/?#:]*)/.exec(url);
    return m ? { scheme: m[1].toLowerCase(), host: m[2].toLowerCase() } : null;
  }
  function isPrivateHost(host) {
    if (host === "localhost" || host === "[::1]" || host.endsWith(".local") || host.endsWith(".internal") || host.endsWith(".localhost")) return true;
    const m = /^(\d+)\.(\d+)\.\d+\.\d+$/.exec(host);
    if (!m) return false;
    const a = Number(m[1]);
    const b = Number(m[2]);
    return a === 0 || a === 10 || a === 127 || a === 192 && b === 168 || a === 172 && b >= 16 && b <= 31 || a === 169 && b === 254;
  }
  var Backend = class {
    constructor(input, host) {
      __publicField(this, "input", input);
      __publicField(this, "host", host);
      __publicField(this, "store");
      __publicField(this, "toolsByLogicalId", /* @__PURE__ */ new Map());
      __publicField(this, "toolsById", /* @__PURE__ */ new Map());
      __publicField(this, "agents", /* @__PURE__ */ new Map());
      __publicField(this, "agentsById", /* @__PURE__ */ new Map());
      __publicField(this, "tablesById", /* @__PURE__ */ new Map());
      __publicField(this, "roles", /* @__PURE__ */ new Map());
      /** The project's teams by logicalId (`permissions.teams`). */
      __publicField(this, "teams", /* @__PURE__ */ new Map());
      __publicField(this, "secretNames", /* @__PURE__ */ new Set());
      __publicField(this, "sealedByDeploy", /* @__PURE__ */ new Set());
      __publicField(this, "apps");
      __publicField(this, "policies", /* @__PURE__ */ new Map());
      __publicField(this, "refIds", /* @__PURE__ */ new Map());
      __publicField(this, "secretNameByLogicalId", /* @__PURE__ */ new Map());
      __publicField(this, "secrets");
      __publicField(this, "timeLimitMs");
      __publicField(this, "lenient");
      __publicField(this, "agentRunner");
      /** The fake Bank accounts and Payments connectors (`bank.*`, `payments.*` and their app routes). */
      __publicField(this, "bank");
      __publicField(this, "stubs", []);
      __publicField(this, "callLog", []);
      __publicField(this, "unstubbed", []);
      __publicField(this, "clockMs");
      __publicField(this, "baseline");
      __publicField(this, "seq", 0);
      /** The identity `run` uses when a call names none. */
      __publicField(this, "defaultAs", null);
      /** Who table triggers run as: the deploying user on the platform. Default the table owner. */
      __publicField(this, "triggerAs", null);
      __publicField(this, "triggers", /* @__PURE__ */ new Map());
      __publicField(this, "events", []);
      /** Text that couldn't be resolved at load: bad `{{ref:...}}` and the like. */
      __publicField(this, "problems", []);
      this.clockMs = Date.parse(DEFAULT_CLOCK);
      this.secrets = input.secrets ?? {};
      this.timeLimitMs = (input.timeLimitSeconds ?? DEFAULT_TIME_LIMIT_SECONDS) * 1e3;
      this.lenient = input.lenientStubs === true;
      this.agentRunner = new AgentRunner(this);
      this.bank = new FakeBank(() => this.isoNow(), (s) => host.sha256(s, "HEX"));
      this.store = new Store(() => this.isoNow(), (s) => host.sha256(s, "HEX"));
      const res = input.manifest.resources ?? {};
      for (const t of res.tables ?? []) {
        const def = tableDefOf(t, fakeId("tb", String(t.logicalId)));
        this.store.add(def);
        this.tablesById.set(def.id, def);
        this.refIds.set(def.logicalId, def.id);
        this.triggers.set(def.logicalId, (t.schema?.dbTriggers ?? []).filter((x) => x.enabled !== false && x.invokeToolActionConfig));
      }
      for (const s of res.secretRefs ?? []) {
        this.secretNames.add(String(s.name));
        this.secretNameByLogicalId.set(String(s.logicalId), String(s.name));
      }
      for (const k of res.appKeys ?? []) {
        this.secretNames.add(String(k.secretName));
        this.sealedByDeploy.add(String(k.secretName));
        this.secretNameByLogicalId.set(String(k.logicalId), String(k.secretName));
      }
      for (const a of res.agents ?? []) {
        const toolRefs = a.toolRefs ?? (a.agent?.tools ?? []).map((t) => t?.toolId).filter((x) => typeof x === "string");
        const agent = { logicalId: String(a.logicalId), id: fakeId("ag", String(a.logicalId)), name: String(a.agent?.name ?? a.name ?? a.logicalId), settings: a.agent ?? {}, toolRefs };
        this.agents.set(agent.logicalId, agent);
        this.agentsById.set(agent.id, agent);
        this.refIds.set(agent.logicalId, agent.id);
      }
      for (const k of ["managers", "scheduledEvents", "webhooks", "mcpServers", "externalConnectors", "workQueues"]) {
        for (const r of res[k] ?? []) this.refIds.set(String(r.logicalId), fakeId("rs", String(r.logicalId)));
      }
      for (const a of res.externalAgents ?? []) this.refIds.set(String(a.logicalId), fakeId("fw", String(a.logicalId)));
      this.apps = input.manifest.apps ?? [];
      for (const a of this.apps) this.refIds.set(String(a.logicalId), fakeId("ap", String(a.logicalId)));
      for (const t of res.tools ?? []) this.refIds.set(String(t.logicalId), fakeId("tl", String(t.logicalId)));
      for (const t of res.tools ?? []) this.addTool(t);
      this.loadRoles();
      this.baseline = this.store.dump();
    }
    /** The variable values a deploy would use: each declared default, then the stage's values. */
    variableValues() {
      const out = {};
      const declared = this.input.manifest.variables ?? {};
      for (const [name, v] of Object.entries(declared)) {
        if (v && typeof v === "object" && v.defaultValue !== void 0 && v.defaultValue !== null) out[name] = v.defaultValue;
      }
      return { ...out, ...this.input.variables ?? {} };
    }
    /** The first stage in autessa.stages.yaml, or null. */
    firstStage() {
      return this.input.stages?.[0] ?? null;
    }
    /** Fills in `{{ref:...}}`, `{{secret:...}}` and `{{name}}`, as a deploy does. */
    resolveText(text, where) {
      const vars = this.input.variables ?? {};
      const declared = this.input.manifest.variables ?? {};
      return text.replace(REF_TOKEN, (m, name) => {
        const id = this.refIds.get(name);
        if (!id) this.problems.push(`${where} names {{ref:${name}}}, which is not in the project.`);
        return id ?? m;
      }).replace(SECRET_TOKEN, (m, name) => {
        const secret = this.secretNameByLogicalId.get(name);
        if (!secret) this.problems.push(`${where} names {{secret:${name}}}, which is not a SecretRef in the project.`);
        return secret ?? m;
      }).replace(VAR_TOKEN, (m, name) => {
        if (ROW_PLACEHOLDER.test(name)) return m;
        if (name in vars) return String(vars[name]);
        const d = declared[name]?.defaultValue;
        return d !== void 0 && d !== null ? String(d) : m;
      });
    }
    addTool(raw) {
      const logicalId = String(raw.logicalId);
      const def = raw.tool ?? {};
      const toolConfig = def.toolConfig ?? {};
      const where = `Tool "${logicalId}"`;
      const config = mapStrings(toolConfig.config ?? {}, (s) => this.resolveText(s, where));
      const hash = raw.source?.hash;
      let script;
      if (hash !== void 0) {
        const text = this.input.sources[hash];
        if (text === void 0) this.problems.push(`${where}: its source file is missing.`);
        else script = this.resolveText(text, where);
      } else if (typeof config.script === "string") {
        script = config.script;
      }
      const tool = {
        logicalId,
        name: String(def.name ?? logicalId),
        id: this.refIds.get(logicalId),
        toolType: String(toolConfig.toolType ?? (script !== void 0 ? "AUTESSA_SCRIPT" : "")),
        config,
        description: String(def.description ?? ""),
        inputSchema: inputSchemaOf(def),
        ...script !== void 0 ? { script } : {}
      };
      this.toolsByLogicalId.set(logicalId, tool);
      this.toolsById.set(tool.id, tool);
    }
    loadRoles() {
      const p = this.input.manifest.permissions ?? {};
      for (const t of p.teams ?? []) this.teams.set(String(t.logicalId), t);
      for (const r of p.roles ?? []) {
        this.roles.set(String(r.logicalId), r);
        this.policies.set(String(r.logicalId), /* @__PURE__ */ new Map());
      }
      const rule = (c) => ({
        columnName: String(c.columnName),
        // No visibility: plain columns read as they are, masked ones stay masked (as on the platform).
        ...c.visibility ? { visibility: String(c.visibility).toUpperCase() } : {},
        ...c.maskStrategy ? { maskStrategy: String(c.maskStrategy) } : {},
        writable: c.writable !== false
      });
      const put = (role, spec) => {
        const list = this.policies.get(role);
        if (!list) {
          this.problems.push(`rowLevelSecurity names role "${role}", which is not in permissions.roles.`);
          return;
        }
        const where = `Role "${role}" on table "${spec.table}"`;
        list.set(String(spec.table), {
          table: String(spec.table),
          rowPredicate: normalizePredicate(spec.rowPredicate, where),
          columnRules: (spec.columnRules ?? []).map(rule),
          writeCheck: String(spec.writeCheck ?? "NONE").toUpperCase(),
          writePredicate: normalizePredicate(spec.writePredicate, where)
        });
      };
      for (const r of p.roles ?? []) for (const tp of r.tablePolicies ?? []) put(String(r.logicalId), tp);
      for (const rls of p.rowLevelSecurity ?? []) put(String(rls.role), rls);
      const squash = (s) => s.replace(/[-_]/g, "").toUpperCase();
      for (const r of p.roles ?? []) {
        const role = String(r.logicalId);
        const writable = /* @__PURE__ */ new Map();
        for (const raw of r.permissions ?? []) {
          const perm = String(raw).trim().toUpperCase();
          const write = perm.endsWith("_WRITE");
          const name = perm.slice(0, perm.length - (write ? 6 : 5));
          for (const t of this.store.tables.values()) {
            if (name === "TABLE" || squash(t.logicalId) === squash(name)) writable.set(t.logicalId, write || writable.get(t.logicalId) === true);
          }
        }
        const list = this.policies.get(role);
        for (const [table, write] of writable) {
          if (list.has(table)) continue;
          const t = this.store.tables.get(table);
          list.set(table, {
            table,
            rowPredicate: null,
            columnRules: write ? [] : t.columns.map((c) => ({ columnName: c.name, writable: false })),
            writeCheck: "NONE",
            writePredicate: null
          });
        }
      }
    }
    // ---------------------------------------------------------------- Test setup
    table(name) {
      const t = this.store.tables.get(name) ?? [...this.store.tables.values()].find((x) => x.name === name);
      if (!t) throw new Error(`No table "${name}" in this project. Tables: ${[...this.store.tables.keys()].join(", ") || "none"}.`);
      return t;
    }
    seed(table, rows) {
      const t = this.table(table);
      return rows.map((r) => plainRow(this.store.seed(t, r)));
    }
    rows(table, where = {}) {
      const t = this.table(table);
      const keys = Object.keys(where ?? {});
      return this.store.rows(t).filter((r) => keys.every((k) => String(k === "id" ? r.id : r.values[k]) === String(where[k]))).map(plainRow);
    }
    stub(s) {
      const problem = s.kind === "sdk" ? sdkStubProblem(s.when?.path) : null;
      if (problem) throw new Error(problem);
      this.stubs.push(s);
    }
    clearStubs() {
      this.stubs = [];
    }
    calls(kind) {
      return kind ? this.callLog.filter((c) => c.kind === kind) : [...this.callLog];
    }
    clearCalls() {
      this.callLog = [];
      this.unstubbed = [];
    }
    now() {
      return this.clockMs;
    }
    isoNow() {
      return new Date(this.clockMs).toISOString();
    }
    setClock(iso) {
      const ms = typeof iso === "number" ? iso : Date.parse(iso);
      if (Number.isNaN(ms)) throw new Error(`Not a time: ${iso}. Use an ISO 8601 time such as 2026-03-01T12:00:00Z.`);
      this.clockMs = ms;
    }
    advance(by) {
      this.clockMs += typeof by === "number" ? by : parseDuration(by);
    }
    /** Marks now as the point `changes()` compares against. */
    snapshot() {
      this.baseline = this.store.dump();
    }
    changes() {
      return this.diff(this.baseline.rows, this.store.dump().rows);
    }
    diff(before, after) {
      const out = {};
      for (const table of Object.keys(after)) {
        const was = new Map((before[table] ?? []).map((r) => [r.id, r]));
        const c = { inserted: [], updated: [], deleted: [] };
        for (const r of after[table]) {
          const prior = was.get(r.id);
          was.delete(r.id);
          if (!prior) c.inserted.push(plainRow(r));
          else if (JSON.stringify(prior.values) !== JSON.stringify(r.values)) c.updated.push({ id: r.id, before: plainRow(prior), after: plainRow(r) });
        }
        for (const r of was.values()) c.deleted.push(plainRow(r));
        if (c.inserted.length || c.updated.length || c.deleted.length) out[table] = c;
      }
      return out;
    }
    /** Empty tables, no stubs or calls, the default clock. */
    reset() {
      this.store.restore({ rows: {}, nextId: 1 });
      this.baseline = this.store.dump();
      this.stubs = [];
      this.events = [];
      this.clearCalls();
      this.clockMs = Date.parse(DEFAULT_CLOCK);
      this.seq = 0;
      this.agentRunner.reset();
      this.bank.load(null);
    }
    /** Sets the fake bank connections and who they are shared with (a test file's `bank`). Null: no connections. */
    setBank(fixture) {
      this.bank.load(fixture);
    }
    // ---------------------------------------------------------------- Identity
    identityOf(as) {
      const given = as === void 0 ? this.defaultAs : as;
      const none = { kind: "OWNER", roles: [], id: "owner", email: "owner@example.test", teams: [], companyRoles: [], appUserId: null, isAppUser: false };
      if (given === null || given === void 0) return none;
      const spec = typeof given === "string" ? { role: given } : given;
      if (spec.anonymous) return { ...none, kind: "ANONYMOUS", id: null, email: null };
      if (spec.system) return { ...none, kind: "SYSTEM", id: null, email: null };
      const named = spec.roles ?? (spec.role ? [spec.role] : []);
      for (const r of named) {
        if (!this.roles.has(r)) throw new Error(`No role "${r}" in this project. Roles: ${[...this.roles.keys()].join(", ") || "none"}.`);
      }
      const byDirectory = this.directoryTeams(spec.user?.department, spec.user?.title);
      const teams = [.../* @__PURE__ */ new Set([...(spec.teams ?? []).map((t) => String(this.teams.get(t)?.name ?? t)), ...byDirectory.members, ...byDirectory.leads])];
      const roles = [...named, ...this.rolesOfTeams(teams).filter((r) => !named.includes(r))];
      const label = (roles[0] ?? "member").toLowerCase();
      return {
        kind: "USER",
        roles,
        id: spec.user?.id ?? `user-${label}`,
        email: spec.user?.email ?? `${label}@example.test`,
        teams,
        ...byDirectory.leads.length ? { leadOf: byDirectory.leads } : {},
        companyRoles: spec.companyRoles ?? [],
        appUserId: spec.appUserId ?? null,
        isAppUser: spec.appUserEmail !== void 0
      };
    }
    /**
     * The project teams (by name) whose directory rule matches a person with this department and job title: a side
     * matches when the department is in its departments OR the title is in its titles, exact, ignoring case and
     * surrounding spaces.
     */
    directoryTeams(department, title) {
      const fold = (v) => typeof v === "string" ? v.trim().toLowerCase() : "";
      const dept = fold(department);
      const job = fold(title);
      const has2 = (list, v) => !!v && Array.isArray(list) && list.some((x) => fold(x) === v);
      const matches2 = (side) => !!side && (has2(side.departments, dept) || has2(side.titles, job));
      const out = { members: [], leads: [] };
      if (!dept && !job) return out;
      for (const t of this.teams.values()) {
        const name = String(t.name ?? t.logicalId);
        if (matches2(t.directory?.members)) out.members.push(name);
        if (matches2(t.directory?.leads)) out.leads.push(name);
      }
      return out;
    }
    /** The project roles with a `TEAM` assignment naming one of these teams. */
    rolesOfTeams(teams) {
      if (!teams.length) return [];
      const names = new Set(teams.map((t) => t.trim().toLowerCase()));
      const out = [];
      for (const [id, r] of this.roles) {
        const assigned = (r.assignments ?? []).some((a) => String(a?.type ?? "").toUpperCase() === "TEAM" && names.has(String(a.name ?? "").trim().toLowerCase()));
        if (assigned) out.push(id);
      }
      return out;
    }
    accessFor(identity, table) {
      const list = [];
      for (const r of identity.roles) {
        const p = this.policies.get(r)?.get(table.logicalId);
        if (p) list.push(p);
      }
      return resolveAccess(identity, list);
    }
    // ---------------------------------------------------------------- Running
    tool(name) {
      const t = this.toolsByLogicalId.get(name) ?? [...this.toolsByLogicalId.values()].find((x) => x.name === name);
      if (!t) throw new Error(`No tool "${name}" in this project. Tools: ${[...this.toolsByLogicalId.keys()].join(", ") || "none"}.`);
      return t;
    }
    agent(name) {
      const a = this.agents.get(name) ?? this.agentsById.get(name) ?? [...this.agents.values()].find((x) => x.name === name);
      if (!a) throw new Error(`No agent "${name}" in this project. Agents: ${[...this.agents.keys()].join(", ") || "none"}.`);
      return a;
    }
    /** @internal Records a call made outside a tool (by an agent run). */
    recordCall(kind, detail) {
      this.record(null, kind, detail);
    }
    /** @internal The reply of the newest matching stub. */
    stubReply(kind, request) {
      const s = this.findStub(kind, request);
      return s ? { found: true, reply: this.replyOf(s, request) } : { found: false, reply: null };
    }
    /** @internal */
    noteUnstubbed(what) {
      this.missing(what);
    }
    /** @internal The host's synchronous model turn, if it has one. */
    hostModelTurn() {
      const h = this.host;
      if (!h.modelTurn) return void 0;
      return (request) => JSON.parse(h.modelTurn(JSON.stringify(request)));
    }
    /** Starts an agent turn. In `autessa` mode, POST the step's `modelTurn` and pass the answer to `agentStep`. */
    agentStart(agent, message, opts = {}) {
      return this.agentRunner.start(agent, message, opts);
    }
    agentStep(conversationId, answer) {
      return this.agentRunner.step(conversationId, answer);
    }
    /** Sends one message to an agent and runs the whole turn, like `run` does for a tool. */
    runAgent(name, message, opts = {}, modelTurn) {
      const before = this.store.dump();
      const firstCall = this.callLog.length;
      const firstUnstubbed = this.unstubbed.length;
      const s = this.agentRunner.chat(name, message, opts, modelTurn);
      const logs = [...s.logs];
      this.drainTriggers(logs);
      return {
        ok: s.error === null,
        response: s.reply,
        json: parseJson(s.reply),
        error: s.error,
        errorCategory: s.errorCategory,
        logs,
        calls: this.callLog.slice(firstCall),
        changes: this.diff(before.rows, this.store.dump().rows),
        unstubbed: this.unstubbed.slice(firstUnstubbed),
        reply: s.reply,
        blocked: s.blocked,
        stopReason: s.stopReason,
        toolCalls: s.toolCalls,
        conversationId: s.conversationId
      };
    }
    /** Runs one tool the way an API caller would: inputs arrive as strings. */
    run(name, inputs = {}, opts = {}) {
      const tool = this.tool(name);
      const identity = this.identityOf(opts.as);
      const before = this.store.dump();
      const firstCall = this.callLog.length;
      const firstUnstubbed = this.unstubbed.length;
      const logs = [];
      const outcome = this.execute(tool, this.platformVars(tool, identity, opts), inputs ?? {}, identity, logs, 0);
      this.drainTriggers(logs);
      const parsed = outcome.response === null ? null : parseJson(outcome.response);
      return {
        ok: outcome.error === null,
        response: outcome.response,
        json: parsed,
        error: outcome.error,
        errorCategory: outcome.errorCategory,
        logs,
        calls: this.callLog.slice(firstCall),
        changes: this.diff(before.rows, this.store.dump().rows),
        unstubbed: this.unstubbed.slice(firstUnstubbed)
      };
    }
    /** Row triggers run after the tool that wrote the row, in order. */
    drainTriggers(logs) {
      for (let guard = 0; this.events.length && guard < 1e3; guard++) {
        const e = this.events.shift();
        for (const t of this.triggers.get(e.table.logicalId) ?? []) {
          if (!triggerMatches(t.condition, e.event, e.row, e.before)) continue;
          const request = t.invokeToolActionConfig.toolExecutionRequest ?? {};
          const tool = this.toolsByLogicalId.get(String(request.toolId));
          if (!tool) continue;
          const rowVars = {};
          for (const k of Object.keys(e.row)) if (e.row[k] !== null && e.row[k] !== void 0) rowVars[k] = String(e.row[k]);
          const inputs = this.fill(request.variables ?? {}, rowVars, {});
          const identity = this.identityOf(this.triggerAs);
          this.callLog.push({ kind: "trigger", by: null, trigger: String(t.triggerName ?? ""), tool: tool.logicalId, inputs });
          const out = this.execute(tool, this.platformVars(tool, identity, { as: this.triggerAs }), inputs, identity, logs, 0);
          if (out.error) logs.push(`[TRIGGER] ${String(t.triggerName ?? tool.logicalId)} failed: ${out.error}`);
        }
      }
    }
    platformVars(tool, identity, opts) {
      const given = opts.as === void 0 ? this.defaultAs : opts.as;
      const appUser = given && typeof given === "object" ? given.appUserEmail : void 0;
      return {
        AUTESSA_COMPANY_ID: COMPANY_ID,
        AUTESSA_TOOL_NAME: tool.name,
        AUTESSA_RUN_ID: `run-${++this.seq}`,
        ...identity.id ? { AUTESSA_ACTING_USER_ID: identity.id, AUTESSA_ACTING_USER_TYPE: "PLATFORM_USER" } : {},
        ...appUser ? { appUserEmail: appUser } : {},
        ...opts.environment ?? {}
      };
    }
    /** Runs a tool of any type. `inherited` are the caller's variables, which a nested tool also sees. */
    execute(tool, inherited, inputs, identity, logs, depth) {
      const vars = { ...inherited };
      const raw = {};
      for (const k of Object.keys(inputs)) {
        if (k === "appUserEmail") continue;
        const v = inputs[k];
        raw[k] = v;
        if (v === void 0 || v === null && depth === 0) continue;
        vars[k] = v === null ? "" : typeof v === "object" ? JSON.stringify(v) : String(v);
      }
      vars["AUTESSA_TOOL_NAME"] = tool.name;
      this.clockMs += 1;
      const replaced = this.findStub("tool", { tool: tool.logicalId, inputs: clone(raw) });
      if (replaced) {
        const reply = this.replyOf(replaced, { tool: tool.logicalId, inputs: clone(raw) });
        return { response: typeof reply === "string" ? reply : JSON.stringify(reply), result: reply, error: null, errorCategory: null };
      }
      if (tool.toolType === "AUTESSA_SCRIPT" && tool.script !== void 0) return this.runScript(tool, vars, raw, identity, logs, depth);
      const result = this.native(tool, vars, raw, identity);
      return { response: typeof result === "string" ? result : JSON.stringify(result), result, error: null, errorCategory: null };
    }
    runScript(tool, vars, raw, identity, logs, depth) {
      const frame = {
        tool,
        vars,
        raw,
        identity,
        logs,
        response: null,
        sleptMs: 0,
        timedOut: false,
        handles: /* @__PURE__ */ new Map(),
        usedSecrets: /* @__PURE__ */ new Set(),
        lastInvocationId: null,
        depth
      };
      const bridge = (op, json) => {
        try {
          const value = this.dispatch(frame, op, JSON.parse(json));
          return JSON.stringify({ value: value === void 0 ? null : value });
        } catch (e) {
          const err = e;
          return JSON.stringify({ thrown: { name: e instanceof ScriptThrow ? e.errorName : "Error", message: err?.message ?? String(e) } });
        }
      };
      const config = JSON.stringify({ variables: vars, seed: this.clockMs % 2147483647 + this.seq });
      const out = JSON.parse(this.host.runScript(PRELUDE, wrapScript(tool.script), `${tool.logicalId}.as`, config, this.timeLimitMs, bridge));
      if (out.ok && !frame.timedOut) return { response: frame.response, result: frame.response, error: null, errorCategory: null };
      if (out.timedOut || frame.timedOut) {
        const seconds = Math.round(this.timeLimitMs / 1e3);
        const error2 = `Script exceeded its wall-clock time limit of ${seconds} second${seconds === 1 ? "" : "s"} and was aborted.`;
        logs.push(`[SCRIPT_TIMEOUT] ${error2}`);
        return { response: null, result: error2, error: error2, errorCategory: "SCRIPT_TIMEOUT" };
      }
      const name = String(out.name ?? "Error");
      const error = out.message ? `${name}: ${String(out.message)}` : name;
      const category = out.syntax || name === "SyntaxError" ? "JS_SYNTAX_ERROR" : name === "ReferenceError" ? "JS_REFERENCE_ERROR" : name === "TypeError" ? "JS_TYPE_ERROR" : "UNKNOWN_ERROR";
      if (category !== "UNKNOWN_ERROR") logs.push(`[${category}] ${error}`);
      return { response: null, result: error, error, errorCategory: category };
    }
    timestamp() {
      return this.isoNow().replace("T", " ").replace("Z", "");
    }
    record(frame, kind, detail) {
      this.callLog.push({ kind, by: frame ? frame.tool.logicalId : null, ...detail });
    }
    dispatch(f, op, a) {
      switch (op) {
        case "clock.now":
          return this.clockMs;
        case "console":
          f.logs.push(`[${this.timestamp()}] [${a[0]}] ${a[1]}`);
          return null;
        case "print":
          f.logs.push(`[OUTPUT] ${a}`);
          return null;
        case "response":
          f.response = a;
          return null;
        case "wait":
          return this.sleep(f, Number(a));
        case "tools.invokeById":
          return this.invokeById(f, a[0], a[1]);
        case "tools.invokeAll":
          return this.invokeAll(f, a);
        case "tools.lastInvocationId":
          return f.lastInvocationId;
        case "agents.invoke":
          return JSON.stringify(this.invokeAgent(f, a[0], a[1], a[2], a[3]));
        case "agents.invokeAll": {
          const runs = typeof a === "string" ? JSON.parse(a) : a;
          return JSON.stringify(runs.map((r) => this.invokeAgent(f, r.agentId, r.message ?? r.userMessage, null, null)));
        }
        case "llm.invoke":
          return JSON.stringify(this.llm(f, String(a[0] ?? ""), String(a[1] ?? ""), a[2]));
        case "api":
          return JSON.stringify(this.http(f, a[0], a[1], a[2]));
        case "secrets.ref":
          return this.secretRef(f, a[0], a[1]);
        case "secrets.verifyHmac": {
          const opts = a[3] ?? {};
          const signature = this.host.hmac(String(opts.algorithm ?? "SHA256"), this.secretValue(f, a[0]), String(a[1]), String(opts.encoding ?? "HEX"));
          return signature.toLowerCase() === String(a[2]).toLowerCase();
        }
        case "secrets.hmac": {
          const opts = a[2] ?? {};
          return this.host.hmac(String(opts.algorithm ?? "SHA256"), this.secretValue(f, a[0]), String(a[1]), String(opts.encoding ?? "HEX"));
        }
        case "secrets.signJwt": {
          const value = this.secretValue(f, a[0]);
          const body = `${this.host.encode(JSON.stringify({ ...a[1] ?? {}, alg: "HS256" }), "BASE64URL")}.${this.host.encode(JSON.stringify(a[2] ?? {}), "BASE64URL")}`;
          return `${body}.${this.host.hmac("SHA256", value, body, "BASE64URL")}`;
        }
        case "crypto.hmac":
          return this.host.hmac(String(a[2]), String(a[0]), String(a[1]), String(a[3]));
        case "crypto.hash":
          return this.host.sha256(String(a[0]), String(a[1]));
        case "crypto.timingSafeEqual":
          return a[0] === null || a[1] === null ? false : this.host.timingSafeEqual(String(a[0]), String(a[1]));
        case "crypto.randomToken": {
          const t = randomTokenArgs(a[0], a[1]);
          return this.host.randomToken(t.length, t.alphabet);
        }
        case "crypto.randomBytes": {
          const b = randomBytesArgs(a[0], a[1]);
          return this.host.randomBytes(b.n, b.encoding);
        }
        case "crypto.randomUUID":
          return this.host.randomUUID();
        case "helper":
          return this.helper(f, a[0], a[1], a[2]);
        case "sdk":
          if (!isSdkMethod(String(a[0]))) throw new ScriptThrow(unknownSdkMessage(String(a[0])), "TypeError");
          return this.sdk(f, a[0], a[1]);
        default:
          throw new Error(`Unknown local runner call ${op}.`);
      }
    }
    sleep(f, ms) {
      f.sleptMs += ms;
      this.clockMs += ms;
      if (f.sleptMs >= this.timeLimitMs) {
        f.timedOut = true;
        throw new ScriptThrow("sleep interrupted");
      }
      return null;
    }
    toolEnvelope(code, message) {
      return JSON.stringify({ error: true, errorCode: code, errorMessage: message });
    }
    invokeById(f, idArg, json) {
      const shown = String(idArg);
      if (idArg === null || idArg === "") return this.toolEnvelope("BAD_TOOL_ID", `Could not resolve tool id '${shown}': toolId is empty`);
      if (typeof idArg === "number" || /^\d+$/.test(shown)) return this.toolEnvelope("BAD_TOOL_ID", `Could not resolve tool id '${shown}': numeric ids are refused. Use {{ref:<logicalId>}}.`);
      const tool = this.toolsById.get(shown);
      if (!tool) {
        if (this.toolsByLogicalId.has(shown)) return this.toolEnvelope("BAD_TOOL_ID", `Could not resolve tool id '${shown}': that is a logical name, and the tenant gives each tool its own id. Use {{ref:${shown}}}.`);
        return this.toolEnvelope("TOOL_NOT_FOUND", `No tool with id ${shown}`);
      }
      if (f.depth + 1 > MAX_DEPTH) return this.toolEnvelope("EXECUTION_ERROR", "Tools call each other too deeply.");
      let inputs = {};
      try {
        inputs = json === null || json === void 0 || json === "" ? {} : JSON.parse(json);
      } catch (e) {
        return this.toolEnvelope("EXECUTION_ERROR", e.message);
      }
      const invocationId = `inv-${++this.seq}`;
      f.lastInvocationId = invocationId;
      this.record(f, "tool", { tool: tool.logicalId, inputs: clone(inputs) });
      const out = this.execute(tool, f.vars, inputs, f.identity, f.logs, f.depth + 1);
      if (out.result === null || out.result === void 0) return this.toolEnvelope("NULL_RESULT", "Executor returned no result");
      return this.unwrap(out.result, invocationId);
    }
    /** One `JSON.parse` always works on the result, however the tool produced it. */
    unwrap(result, invocationId) {
      if (typeof result === "string") {
        const t = result.trim();
        if (t.startsWith("{") || t.startsWith("[")) {
          const parsed = parseJson(result);
          if (parsed && !Array.isArray(parsed) && parsed.invocationId === void 0) return JSON.stringify({ ...parsed, invocationId });
          return result;
        }
        return JSON.stringify(result);
      }
      if (result && typeof result === "object" && !Array.isArray(result) && result.invocationId === void 0) return JSON.stringify({ ...result, invocationId });
      return JSON.stringify(result);
    }
    invokeAll(f, a) {
      const list = typeof a === "string" ? JSON.parse(a) : a;
      return JSON.stringify(list.map((e) => {
        const vars = e.variablesJson ?? (e.variables !== void 0 ? JSON.stringify(e.variables) : null);
        return JSON.parse(this.invokeById(f, e.toolId, typeof vars === "string" ? vars : vars === null ? null : JSON.stringify(vars)));
      }));
    }
    // ---------------------------------------------------------------- Stubs
    findStub(kind, request) {
      for (let i = this.stubs.length - 1; i >= 0; i--) {
        const s = this.stubs[i];
        if (s.kind !== kind || s.times !== void 0 && s.times <= 0) continue;
        if (stubMatches(kind, s.when, request)) {
          if (s.times !== void 0) s.times--;
          return s;
        }
      }
      return null;
    }
    replyOf(s, request) {
      if (s.fn) return s.fn(request);
      if (s.callback && this.host.callback) return JSON.parse(this.host.callback(s.callback, JSON.stringify(request)));
      return clone(s.reply);
    }
    missing(what) {
      this.unstubbed.push(what);
    }
    llm(f, system, user, maxTokens) {
      const request = { system, user, maxTokens: maxTokens ?? null };
      this.record(f, "llm", request);
      const s = this.findStub("llm", request);
      if (!s) {
        if (this.lenient) return { success: true, id: "local", content: "(local reply: no model runs here)" };
        this.missing(`llm: ${user.slice(0, 80)}`);
        return { success: false, errorCode: "NOT_STUBBED", errorMessage: "No LLM stub matched this call. Add one with stubs.llm in the test case or harness.llm(...)." };
      }
      const reply = this.replyOf(s, request);
      if (reply && reply.error) return { success: false, errorCode: String(reply.error.code ?? "INVOCATION_ERROR"), errorMessage: String(reply.error.message ?? "stubbed failure") };
      const content = typeof reply === "string" ? reply : reply && reply.content !== void 0 ? reply.content : JSON.stringify(reply);
      return { success: true, id: `local-${++this.seq}`, content: typeof content === "string" ? content : JSON.stringify(content), ...reply?.usage ? { usage: reply.usage } : {} };
    }
    invokeAgent(f, idArg, message, images, promptVariables) {
      const agent = this.agentsById.get(String(idArg));
      if (!agent) {
        const hint = this.agents.has(String(idArg)) ? ` Use {{ref:${String(idArg)}}}.` : "";
        return { success: false, error: `No agent with id ${String(idArg)}.${hint}`, errorKind: "AGENT_NOT_FOUND" };
      }
      const request = { agent: agent.logicalId, message: String(message ?? ""), ...images ? { images } : {}, ...promptVariables ? { promptVariables } : {} };
      this.record(f, "agent", request);
      const s = this.findStub("agent", request);
      if (!s) {
        if (this.lenient) return { success: true, content: `(local reply from ${agent.name}: no model runs here)`, conversationId: `conv-${++this.seq}` };
        this.missing(`agent ${agent.logicalId}: ${request.message.slice(0, 80)}`);
        return { success: false, error: `No agent stub matched ${agent.logicalId}. Add one with stubs.agents in the test case or harness.agent(...).`, errorKind: "NOT_STUBBED" };
      }
      const reply = this.replyOf(s, request);
      if (reply && reply.error) return { success: false, error: String(reply.error.message ?? reply.error), errorKind: String(reply.error.code ?? "AGENT_FAILED") };
      const content = typeof reply === "string" ? reply : reply?.content ?? JSON.stringify(reply);
      return { success: true, content, conversationId: `conv-${++this.seq}` };
    }
    secretValue(f, name) {
      const n = String(name);
      if (!this.secretNames.has(n)) throw new ScriptThrow(`SECRET_USE_DENIED: "${n}" is not a SecretRef in this project.`);
      const value = this.secrets[n];
      if (value === void 0) {
        if (this.lenient || this.sealedByDeploy.has(n)) return "local-placeholder-secret";
        throw new ScriptThrow(`SECRET_USE_DENIED: no value for "${n}". Add it to .env.test.`);
      }
      f.usedSecrets.add(n);
      return value;
    }
    secretRef(f, name, opts) {
      this.secretValue(f, name);
      const handle = `[[autessa-secret:${f.handles.size + 1}-${++this.seq}]]`;
      f.handles.set(handle, { name: String(name), encoding: String(opts?.encoding ?? "raw"), username: opts?.username ?? null });
      return handle;
    }
    secretForm(h) {
      const value = this.secrets[h.name] ?? "local-placeholder-secret";
      if (h.encoding !== "basic") return value;
      return this.host.encode(h.username !== null ? `${h.username}:${value}` : `${value}:`, "BASE64");
    }
    fillSecrets(f, text) {
      let sent = text;
      let shown = text;
      if (f) {
        for (const [handle, h] of f.handles) {
          sent = sent.split(handle).join(this.secretForm(h));
          shown = shown.split(handle).join(`[secret:${h.name}]`);
        }
      }
      return { sent, shown };
    }
    http(f, method, requestJson, bodyArg) {
      const fail = (code, message) => ({ error: true, errorCode: code, errorMessage: message, statusCode: -1, body: "", headers: {} });
      let req;
      try {
        req = typeof requestJson === "string" ? JSON.parse(requestJson) : requestJson;
      } catch (e) {
        return fail("UNKNOWN_ERROR", e.message);
      }
      const endpoint = String(req?.endpoint ?? "");
      const parsed = hostOf(endpoint);
      if (!parsed || parsed.scheme !== "http" && parsed.scheme !== "https" || isPrivateHost(parsed.host)) {
        return fail("SSRF_BLOCKED", "Requests to private addresses are not allowed");
      }
      const bodyValue = bodyArg ?? req.body;
      const body = bodyValue === void 0 || bodyValue === null ? null : typeof bodyValue === "string" ? bodyValue : JSON.stringify(bodyValue);
      const allText = `${endpoint}${JSON.stringify(req.headers ?? {})}${body ?? ""}`;
      const usesSecret = f !== null && [...f.handles.keys()].some((h) => allText.includes(h));
      if (usesSecret && (parsed.scheme !== "https" || [...f.handles.keys()].some((h) => hostOf(endpoint)?.host.includes(h.toLowerCase())))) {
        return fail("SECRET_HOST_NOT_ALLOWED", "A secret can only be sent over https, and never in the hostname.");
      }
      const url = this.fillSecrets(f, endpoint);
      const headersOut = {};
      const headersSent = {};
      for (const k of Object.keys(req.headers ?? {})) {
        const v = this.fillSecrets(f, String(req.headers[k]));
        headersOut[k] = v.shown;
        headersSent[k] = v.sent;
      }
      const bodyText = body === null ? null : this.fillSecrets(f, body);
      const request = { method, url: url.shown, headers: headersOut, body: bodyText?.shown ?? null };
      this.record(f, "http", request);
      const matched = this.findStub("http", { ...request, sentUrl: url.sent });
      if (!matched) {
        if (this.lenient) return { statusCode: 200, body: "{}", headers: { "content-type": "application/json" } };
        this.missing(`http: ${method} ${url.shown}`);
        return fail("IO_ERROR", `No HTTP stub matched ${method} ${url.shown}. Local tests never reach the network; add one with stubs.http or harness.http(...).`);
      }
      const reply = this.replyOf(matched, { ...request, sentHeaders: headersSent, sentBody: bodyText?.sent ?? null });
      if (reply && reply.error) return fail(String(reply.error.code ?? "IO_ERROR"), String(reply.error.message ?? "stubbed failure"));
      const status = Number(reply?.status ?? reply?.statusCode ?? 200);
      const bodyOut = reply?.body === void 0 ? "" : typeof reply.body === "string" ? reply.body : JSON.stringify(reply.body);
      const headers = reply?.headers ?? {};
      return { statusCode: status, body: this.redact(f, bodyOut), headers: mapStrings(headers, (s) => this.redact(f, s)) };
    }
    /** A service that echoes a secret back can't leak it into the script. */
    redact(f, text) {
      if (!f) return text;
      let out = text;
      for (const n of f.usedSecrets) {
        const v = this.secrets[n];
        if (v === void 0 || v.length < 4) continue;
        for (const form of [v, this.host.encode(v, "BASE64"), this.host.encode(v, "BASE64URL")]) out = out.split(form).join("[redacted secret]");
      }
      return out;
    }
    helper(f, name, method, args2) {
      const path = `${name}.${method}`;
      if (path === "db.upsertByExternalId") return this.upsert(f, args2[0], args2[1], args2[2]);
      this.record(f, "helper", { path, args: clone(args2) });
      if (name === "metrics" && (method === "count" || method === "gauge")) return this.metric(f, method, args2);
      if (name === "metrics") return null;
      const s = this.findStub("helper", { path, args: args2 });
      if (s) return this.replyOf(s, { path, args: args2 });
      if (name === "bank" || name === "payments") {
        if (!FakeBank.has(name, method)) throw new ScriptThrow(`${path} is not a function`, "TypeError");
        return this.bank.script(name, method, args2, this.bankCaller(f.identity));
      }
      if (path === "connector.listConnectors") {
        const listed = this.bank.listConnectors(this.bankCaller(f.identity));
        if (listed !== null) return listed;
      }
      if (name === "connector") {
        this.missing(`helper: ${path}`);
        return JSON.stringify({ error: true, errorCode: "NOT_STUBBED", errorMessage: `No stub for ${path}. Add one with stubs.helpers.` });
      }
      throw new ScriptThrow(`${path} isn't available in local testing. Stub it with stubs.helpers, or test it in a tenant.`);
    }
    /**
     * `metrics.count` and `metrics.gauge`, as on the platform: true for a metric the project declares, of the right kind;
     * otherwise false, never thrown, with the reason noted once per name in the run's log.
     */
    metric(f, method, args2) {
      const name = String(args2[0] ?? "");
      const declared = (this.input.manifest.resources?.metrics ?? []).find((m) => String(m.name ?? m.logicalId) === name);
      const gauge = method === "gauge";
      const given = gauge ? args2[args2.length === 2 ? 1 : 2] : args2[2];
      const value = given === void 0 || given === null ? gauge ? NaN : 1 : Number(given);
      const kind = String(declared?.kind ?? "COUNT");
      let why = null;
      if (!Number.isFinite(value) || value < 0 || value > 1e12) why = "the number must be from 0 to 1000000000000.";
      else if (!declared) why = `"${name}" isn't one of this project's metrics. Declare it in the project's metrics and deploy.`;
      else if (kind === "GAUGE" !== gauge) why = `"${name}" is a ${kind} metric: use metrics.${kind === "GAUGE" ? "gauge" : "count"}.`;
      if (why === null) return true;
      const note = `metrics: "${name}" was not kept: ${why}`;
      if (!f.logs.includes(note)) f.logs.push(note);
      return false;
    }
    tableById(id) {
      const key = String(id);
      return this.tablesById.get(key) ?? this.store.tables.get(key) ?? null;
    }
    upsert(f, tableId, key, rowsJson) {
      const t = this.tableById(tableId);
      if (!t) return JSON.stringify({ error: true, errorCode: "TABLE_NOT_FOUND", errorMessage: `No table with id ${String(tableId)}.` });
      const access = this.accessFor(f.identity, t);
      const rows = typeof rowsJson === "string" ? JSON.parse(rowsJson) : rowsJson;
      let inserted = 0;
      let updated = 0;
      try {
        for (const cells of rows) {
          const want = cellValue(cells[key]);
          const existing = this.store.scope(t, access).find((r) => String(r.values[key]) === String(want));
          if (existing) {
            this.store.update(t, existing.id, cells, access);
            updated++;
          } else {
            this.store.insert(t, cells, access);
            inserted++;
          }
        }
      } catch (e) {
        if (e instanceof DbError) return JSON.stringify({ error: true, errorCode: e.code, errorMessage: e.message });
        throw e;
      }
      return JSON.stringify({ inserted, updated });
    }
    sdk(f, path, body) {
      this.record(f, "sdk", { path, body: clone(body) });
      const s = this.findStub("sdk", { path, body });
      if (s) {
        const reply = this.replyOf(s, { path, body });
        if (reply && reply.errors) return { ok: false, errors: reply.errors };
        return { ok: true, status: 200, data: reply };
      }
      if (path === "user.role") {
        const i = f.identity;
        if (i.isAppUser || !i.email) return { ok: false, errorCode: "SDK_IDENTITY_UNAVAILABLE", errors: ["This run has no signed-in member."] };
        return { ok: true, status: 200, data: { user: { id: i.id, email: i.email }, roles: i.companyRoles } };
      }
      const data = this.sdkTable(f, path, body) ?? this.sdkShares(f, path, body);
      if (data !== void 0) return data;
      const bank = /^poweruser\.((?:connectors\.bank|payments\.transfers)\..+)$/.exec(path);
      if (bank) {
        const r = this.bank.appCall(bank[1].split(".").join("/"), body, this.bankCaller(f.identity));
        if (r) return r.status === 200 ? { ok: true, status: 200, data: r.body } : { ok: false, status: r.status, errors: r.body.errors, body: r.body };
      }
      if (this.lenient) return { ok: true, status: 200, data: {} };
      this.missing(`sdk: ${path}`);
      return { ok: false, errors: [`No stub for autessa.${path}. Add one with stubs.sdk.`] };
    }
    /**
     * `autessa.autessadb.shares.*` against the in-memory shares, with the platform's rules: table admins (here, the owner),
     * people whose role sees every row and editors of the rows may share; anyone may drop their own share; the last editor
     * stays.
     */
    sdkShares(f, path, body) {
      const m = /^autessadb\.shares\.(share|list|unshare)$/.exec(path);
      if (!m) return void 0;
      const t = this.tableById(body?.tableId);
      if (!t) return { ok: false, status: 404, errors: [`No table with id ${String(body?.tableId)}.`] };
      if (!t.rowShares) return { ok: false, status: 400, errors: ["Row sharing isn't turned on for this table."] };
      const i = f.identity;
      const access = this.accessFor(i, t);
      const keys = i.kind === "USER" && !i.isAppUser && i.id ? shareKeysOf(i) : [];
      if (!access.exempt && !keys.length) return { ok: false, status: 403, errors: ["Only a person at the company can share rows."] };
      const store = this.store;
      const live = (s) => s.kind === "GROUP" ? s.group === t.rowShares.group : s.table === t.logicalId;
      let target;
      if (m[1] === "unshare") {
        const share = store.shares.find((x) => x.id === String(body?.shareId) && live(x));
        if (!share) return { ok: false, status: 404, errors: ["Not found, or you don't have access to it."] };
        target = share.kind === "GROUP" ? { kind: "GROUP", key: share.key } : { kind: "ROW", rowId: share.rowId };
      } else if ((body?.rowId === void 0 || body?.rowId === null) === !body?.groupKey) {
        return { ok: false, status: 400, errors: ["Name either one row (rowId) or one share group (groupKey)."] };
      } else {
        target = body.groupKey ? { kind: "GROUP", key: String(body.groupKey) } : { kind: "ROW", rowId: body.rowId };
      }
      const of = (x) => store.shares.filter((s) => s.kind === x.kind && live(s) && (x.kind === "GROUP" ? s.key === x.key : String(s.rowId) === String(x.rowId)));
      const shares = of(target);
      const holds = shares.some((s) => keys.includes(s.principalKey));
      const rowKey = target.kind === "ROW" ? store.groupKeyOf(t, store.rows(t).find((r) => String(r.id) === String(target.rowId)) ?? { id: 0, createdAt: "", updatedAt: "", values: {} }) : null;
      const editor = (list) => list.some((s) => s.role === "EDITOR" && keys.includes(s.principalKey));
      const manager = access.exempt || access.rows === null && !access.denyAll && i.roles.some((r) => this.policies.get(r)?.has(t.logicalId)) || editor(shares) || rowKey !== null && editor(of({ kind: "GROUP", key: rowKey }));
      const view = (s) => ({
        id: s.id,
        targetKind: s.kind,
        rowId: s.rowId,
        shareGroup: s.group,
        groupKey: s.key,
        principalType: s.principalKey.startsWith("T:") ? "TEAM" : s.principalKey.startsWith("C:") ? "COMPANY" : "USER",
        principalKey: s.principalKey,
        role: s.role
      });
      const lastEditor = (s) => s.role === "EDITOR" && !shares.some((x) => x !== s && x.role === "EDITOR");
      if (m[1] === "list") {
        if (!manager && !holds) return { ok: false, status: 404, errors: ["Not found, or you don't have access to it."] };
        return { ok: true, status: 200, data: { shares: shares.map(view) } };
      }
      if (m[1] === "unshare") {
        const share = store.shares.find((x) => x.id === String(body.shareId));
        if (!manager && !keys.includes(share.principalKey)) return { ok: false, status: 404, errors: ["Not found, or you don't have access to it."] };
        if (lastEditor(share)) return { ok: false, status: 409, errors: ["This is the last editor of the shared rows, so it can't be removed. Make someone else an editor first."] };
        store.shares = store.shares.filter((x) => x !== share);
        return { ok: true, status: 200, data: { shares: [] } };
      }
      if (!manager) {
        return holds ? { ok: false, status: 403, errors: ["Only an editor of these rows can share them."] } : { ok: false, status: 404, errors: ["Not found, or you don't have access to it."] };
      }
      const role = String(body.role ?? "VIEWER").toUpperCase();
      if (role !== "VIEWER" && role !== "EDITOR") return { ok: false, status: 400, errors: ["role must be VIEWER or EDITOR"] };
      const saved = [];
      for (const p of body.principals ?? []) {
        const type = String(p?.type ?? "").toUpperCase();
        const key = type === "TEAM" ? `T:${String(p.teamName ?? p.teamId)}` : type === "COMPANY" ? "C:company" : type === "USER" ? `U:${String(p.userId ?? p.email)}` : null;
        if (!key) return { ok: false, status: 400, errors: ["principal type must be USER, TEAM or COMPANY"] };
        const existing = shares.find((s) => s.principalKey === key);
        if (existing) {
          if (role !== "EDITOR" && lastEditor(existing)) return { ok: false, status: 409, errors: ["This is the last editor of the shared rows, so it can't become a viewer. Make someone else an editor first."] };
          existing.role = role;
          saved.push(existing);
          continue;
        }
        const share = {
          id: `rs_${store.shares.length + 1}`,
          kind: target.kind,
          principalKey: key,
          role,
          ...target.kind === "GROUP" ? { group: t.rowShares.group, key: target.key } : { table: t.logicalId, rowId: target.rowId }
        };
        store.shares.push(share);
        saved.push(share);
      }
      return { ok: true, status: 200, data: { shares: saved.map(view) } };
    }
    /** The `autessa.autessadb.query.*` row calls run against the in-memory tables. */
    sdkTable(f, path, body) {
      const m = /^autessadb\.query\.(query|getData|getSingleRow|insert|update|deleteRow)$/.exec(path);
      if (!m) return void 0;
      const t = this.tableById(body?.tableId);
      if (!t) return { ok: false, status: 404, errors: [`No table with id ${String(body?.tableId)}.`] };
      const access = this.accessFor(f.identity, t);
      try {
        switch (m[1]) {
          case "query":
          case "getData":
            return { ok: true, status: 200, data: this.store.query(t, body, access) };
          case "getSingleRow": {
            const row = this.store.scope(t, access).find((r) => String(r.id) === String(body.rowId));
            return row ? { ok: true, status: 200, data: { row: this.store.wireRow(t, row, access) } } : { ok: false, status: 404, errors: [`Row with ID ${String(body.rowId)} not found`] };
          }
          case "insert":
            return { ok: true, status: 200, data: { insertedId: this.store.insert(t, body.values, access).id } };
          case "update": {
            const u = this.store.update(t, body.rowId, body.values, access);
            return { ok: true, status: 200, data: { updatedId: u.newRow.id, oldRow: this.store.flat(t, u.oldRow, access), newRow: this.store.flat(t, u.newRow, access) } };
          }
          default: {
            const byId = { whereGroups: [{ conditions: [{ columnName: "id", operator: "EQUALS", value: body.rowId }] }] };
            return { ok: true, status: 200, data: { deletedCount: this.store.delete(t, byId, access).length } };
          }
        }
      } catch (e) {
        if (e instanceof DbError) return { ok: false, status: 400, errors: [e.message] };
        throw e;
      }
    }
    // ---------------------------------------------------------------- Native tools
    /** Fills `@@{name}` in a tool's config. An unset lone placeholder means the field wasn't given. */
    fill(config, vars, raw) {
      const one = (v) => {
        if (typeof v === "string") {
          const lone = LONE_VAR.exec(v.trim());
          if (lone) {
            const k = lone[1];
            if (raw[k] !== void 0 && raw[k] !== null && typeof raw[k] === "object") return raw[k];
            if (k in vars) return vars[k];
            return void 0;
          }
          return v.replace(ANY_VAR, (_m, k, d) => vars[k] ?? d ?? "");
        }
        if (Array.isArray(v)) return v.map(one);
        if (v && typeof v === "object") {
          const out = {};
          for (const k of Object.keys(v)) {
            const x = one(v[k]);
            if (x !== void 0) out[k] = x;
          }
          return out;
        }
        return v;
      };
      return one(config);
    }
    native(tool, vars, raw, identity) {
      const cfg = this.fill(tool.config, vars, raw);
      const by = { tool, vars, raw, identity, logs: [], response: null, sleptMs: 0, timedOut: false, handles: /* @__PURE__ */ new Map(), usedSecrets: /* @__PURE__ */ new Set(), lastInvocationId: null, depth: 0 };
      const type = tool.toolType;
      if (type.startsWith("AUTESSADB_")) return this.dbTool(tool, type, cfg, identity);
      if (type === "SEND_SMS") {
        if (!cfg.phoneConfigId || !cfg.toPhoneNumber || !cfg.message) return { success: false, errorCode: "INVALID_CONFIG", errorMessage: "Missing required fields: phoneConfigId, toPhoneNumber and message" };
        const request = { to: String(cfg.toPhoneNumber), message: String(cfg.message) };
        this.record(by, "sms", request);
        const s = this.findStub("sms", request);
        const reply = s ? this.replyOf(s, request) : null;
        if (reply?.error) return { success: false, errorCode: String(reply.error.code ?? "SEND_FAILED"), errorMessage: String(reply.error.message ?? "stubbed failure") };
        return { success: true, messageId: `msg-${++this.seq}`, status: "queued", from: "+15550100", to: request.to, segments: 1, ...reply ?? {} };
      }
      if (type === "SEND_EMAIL") {
        const request = { to: String(cfg.recipientEmail ?? ""), cc: cfg.ccEmails ?? [], subject: String(cfg.subject ?? ""), body: String(cfg.messageBody ?? ""), html: cfg.isHtml === true || cfg.isHtml === "true" };
        this.record(by, "email", request);
        const s = this.findStub("email", request);
        const reply = s ? this.replyOf(s, request) : null;
        if (reply?.error) return { success: false, errorCode: String(reply.error.code ?? "SEND_FAILED"), errorMessage: String(reply.error.message ?? "stubbed failure") };
        return { success: true, ...reply ?? {} };
      }
      if (type === "LLM_CALL") return this.llm(by, "", String(cfg.promptTemplate ?? ""), cfg.maxOutputTokens);
      if (type === "API_CALL") {
        return this.http(by, String(cfg.method ?? "GET").toUpperCase(), { endpoint: cfg.url, headers: cfg.headers, body: cfg.body }, null);
      }
      this.record(by, "tool", { tool: tool.logicalId, type });
      if (this.lenient) return { success: true };
      this.missing(`tool ${tool.logicalId} (${type})`);
      return { error: true, errorCode: "NOT_STUBBED", errorMessage: `Tool ${tool.logicalId} is a ${type || "native"} tool. Stub it with stubs.tools in the test case or harness.tool(...).` };
    }
    emit(table, event, row, before) {
      if (this.triggers.get(table.logicalId)?.length) this.events.push({ table, event, row: plainRow(row), before: before ? plainRow(before) : null });
      return row;
    }
    dbTool(tool, type, cfg, identity) {
      const code = type.replace("AUTESSADB_", "").replace("_TABLE", "");
      const fail = (c, m) => ({ error: true, errorCode: c, errorMessage: m });
      const table = this.tableById(cfg.tableId);
      if (!table) return fail("TABLE_ACCESS_DENIED", `Tool ${tool.logicalId} names table "${String(cfg.tableId ?? "")}", which is not in the project.`);
      const access = this.accessFor(identity, table);
      const list = (v) => typeof v === "string" ? v.trim() === "" ? void 0 : JSON.parse(v) : v;
      const object = (v) => typeof v === "string" && v.trim() !== "" ? JSON.parse(v) : v;
      const snapshot = this.store.dump();
      try {
        switch (type) {
          case "AUTESSADB_QUERY_TABLE":
            return this.store.query(table, { ...cfg, whereGroups: list(cfg.whereGroups), orderBy: list(cfg.orderBy) }, access);
          case "AUTESSADB_INSERT":
            return { insertedId: this.emit(table, "INSERT", this.store.insert(table, object(cfg.values), access), null).id, computationStatus: null };
          case "AUTESSADB_UPDATE": {
            const u = this.store.update(table, cfg.rowId, object(cfg.values), access);
            this.emit(table, "UPDATE", u.newRow, u.oldRow);
            return { updatedId: u.newRow.id, computationStatus: null, oldRow: this.store.flat(table, u.oldRow, access), newRow: this.store.flat(table, u.newRow, access) };
          }
          case "AUTESSADB_DELETE": {
            const groups = list(cfg.whereGroups);
            if (!groups || !groups.length) return fail("MISSING_WHERE_GROUPS", "Delete needs whereGroups.");
            const gone = this.store.delete(table, { whereGroups: groups, groupsLogicalOperator: cfg.groupsLogicalOperator }, access);
            return { tableId: table.id, deletedCount: gone.length, deletedRows: gone.map((r) => this.store.flat(table, r, access)) };
          }
          case "AUTESSADB_BULK_INSERT": {
            const rows = list(cfg.rows) ?? [];
            const results = rows.map((r, inputIndex) => ({ inputIndex, insertedId: this.emit(table, "INSERT", this.store.insert(table, r, access), null).id }));
            return { insertedCount: results.length, computationStatus: null, results };
          }
          case "AUTESSADB_BULK_UPDATE": {
            const rows = list(cfg.rows ?? cfg.updates) ?? [];
            const results = rows.map((r, inputIndex) => ({ inputIndex, updatedId: this.store.update(table, r.rowId ?? r.id, r.values, access).newRow.id }));
            return { updatedCount: results.length, computationStatus: null, results };
          }
          case "AUTESSADB_BULK_DELETE": {
            const ids = list(cfg.rowIds ?? cfg.ids) ?? [];
            const gone = this.store.delete(table, { whereGroups: [{ conditions: [{ columnName: "id", operator: "IN", value: ids }] }] }, access);
            return { deletedCount: gone.length, results: gone.map((r) => ({ rowId: r.id })) };
          }
          default:
            this.missing(`tool ${tool.logicalId} (${type})`);
            return fail("NOT_STUBBED", `Tool ${tool.logicalId} is a ${type} tool, which local tests don't run. Stub it with stubs.tools.`);
        }
      } catch (e) {
        if (type.includes("BULK")) this.store.restore(snapshot);
        if (e instanceof DbError) return fail(`${code}_FAILED`, e.message);
        if (e instanceof SyntaxError) return fail("INVALID_CONFIG", `Failed to build config for tool ${tool.logicalId}: ${e.message}`);
        throw e;
      }
    }
    /** App calls: run a tool for an API caller. Script failures come back as errors on the result. */
    httpTool(toolId, variables, as) {
      const ref = /^\{\{\s*ref:(.+?)\s*\}\}$/.exec(toolId);
      const tool = this.toolsById.get(toolId) ?? this.toolsByLogicalId.get(ref ? ref[1] : toolId);
      if (!tool) return { errors: [`No tool with id ${toolId}.`] };
      const r = this.run(tool.logicalId, variables ?? {}, as === void 0 ? {} : { as });
      if (!r.ok) return { result: r.error, errors: [r.error] };
      return { result: r.response };
    }
    /** An app's agent turn. With `models: 'autessa'` it runs the agent loop on Autessa's models. */
    agentReply(agentId, message, conversationId) {
      const ref = /^\{\{\s*ref:(.+?)\s*\}\}$/.exec(agentId);
      const id = ref ? this.agents.get(ref[1])?.id ?? agentId : this.agents.get(agentId)?.id ?? agentId;
      if (this.input.models !== "autessa") return this.invokeAgent(null, id, message, null, null);
      const agent = this.agentsById.get(id);
      if (!agent) return { success: false, error: `No agent with id ${agentId}.`, errorKind: "AGENT_NOT_FOUND" };
      const s = this.agentRunner.chat(agent.logicalId, message, { models: "autessa", ...conversationId ? { conversationId } : {} });
      if (s.error) return { success: false, error: s.error, errorKind: s.errorCategory ?? "AGENT_FAILED" };
      return { success: true, content: s.reply ?? "", conversationId: s.conversationId, toolCalls: s.toolCalls };
    }
    /**
     * Who a `bank.*`, `payments.*` or bank route call acts as, from the run's identity, as the platform's connector
     * rule sees it: a signed-in person (the default owner too), an app's visitor (an app user or an anonymous visitor,
     * through the fixture's `app`, else the project's only app), or a system run with neither.
     */
    bankCaller(identity) {
      if (identity.kind === "SYSTEM") return { person: null, app: null };
      if (identity.kind === "ANONYMOUS" || identity.isAppUser) {
        const named = this.bank.appName();
        const app = named !== void 0 ? this.apps.find((a) => String(a.logicalId) === named || String(a.name ?? "") === named) : this.apps.length === 1 ? this.apps[0] : void 0;
        const names = [app ? String(app.logicalId) : named, app?.name !== void 0 ? String(app.name) : void 0].filter((n) => !!n);
        return { person: null, app: names.length ? names : null };
      }
      const ids = [identity.id, identity.email].filter((x) => !!x);
      return { person: { ids, teams: identity.teams }, app: null };
    }
    /** The `autessa.autessadb.*` paths for an app. */
    /** A call the app makes that a dev seed can answer with a stub. */
    httpSdk(path, body, as) {
      return this.sdk({ tool: { logicalId: "app" }, identity: this.identityOf(as) }, path, body);
    }
    httpTable(path, body, as) {
      const ref = /^\{\{\s*ref:(.+?)\s*\}\}$/.exec(String(body?.tableId ?? ""));
      const req = ref ? { ...body, tableId: ref[1] } : body;
      const frame = { tool: { logicalId: "app" }, identity: this.identityOf(as) };
      return this.sdkTable(frame, path, req);
    }
  };
  function triggerMatches(condition, event, row, before) {
    const wanted = String(condition?.event ?? "ANY").toUpperCase();
    if (wanted !== "ANY" && wanted !== event) return false;
    for (const f of condition?.columnFilters ?? []) {
      const v = row[f.columnName];
      const want = cellValue(f.compareValue);
      const op = String(f.operator);
      const ok = op === "EQUALS" ? String(v) === String(want) : op === "NOT_EQUALS" ? String(v) !== String(want) : op === "NULL" ? v === null || v === void 0 : op === "NOT_NULL" ? v !== null && v !== void 0 : op === "CHANGED" ? before !== null && JSON.stringify(before[f.columnName]) !== JSON.stringify(v) : true;
      if (!ok) return false;
    }
    return true;
  }
  function contains(text, needle) {
    return String(text).toLowerCase().includes(String(needle).toLowerCase());
  }
  function stubMatches(kind, when, r) {
    if (when === void 0 || when === null) return true;
    switch (kind) {
      case "llm":
        return (when.userContains === void 0 || contains(r.user, when.userContains)) && (when.systemContains === void 0 || contains(r.system, when.systemContains));
      case "agent":
        return (when.agent === void 0 || when.agent === r.agent) && (when.messageContains === void 0 || contains(r.message, when.messageContains)) && (when.turn === void 0 || Number(when.turn) === Number(r.turn ?? 1));
      case "http":
        return (when.method === void 0 || String(when.method).toUpperCase() === r.method) && (when.url === void 0 || urlMatches(String(when.url), r.url));
      case "sms":
      case "email":
        return when.to === void 0 || when.to === r.to;
      case "tool":
        return when.tool === void 0 || when.tool === r.tool;
      default:
        return when.path === void 0 || when.path === r.path;
    }
  }
  function parseDuration(text) {
    const m = /^\s*(\d+(?:\.\d+)?)\s*(ms|s|m|h|d)\s*$/.exec(text);
    if (!m) throw new Error(`Not a duration: "${text}". Use 500ms, 30s, 5m, 2h or 3d.`);
    return Number(m[1]) * { ms: 1, s: 1e3, m: 6e4, h: 36e5, d: 864e5 }[m[2]];
  }

  // src/harness/core/http.ts
  var TABLE_ROUTES = {
    query: "query",
    "get-data": "getData",
    "get-single-row": "getSingleRow",
    insert: "insert",
    update: "update",
    "delete-row": "deleteRow"
  };
  var devConversations = 0;
  function handleHttp(backend, dev, method, path, bodyText) {
    const body = bodyText ? safeJson(bodyText) : {};
    const actor = dev.actors.find((a) => a.id === dev.actorId) ?? dev.actors[0];
    const as = actor ? actor.as : null;
    if (path === "/__autessa/state") {
      return { status: 200, body: { actor: actor?.id ?? null, actors: dev.actors.map((a) => ({ id: a.id, label: a.label, group: a.group ?? "" })) } };
    }
    if (path === "/__autessa/actor" && method === "POST") {
      if (!dev.actors.some((a) => a.id === body.id)) return { status: 400, body: { errors: [`No actor ${String(body.id)}.`] } };
      dev.actorId = String(body.id);
      return { status: 200, body: { actor: dev.actorId } };
    }
    if (path === "/__autessa/reset" && method === "POST") {
      dev.reset();
      return { status: 200, body: { ok: true } };
    }
    if (path === "/__autessa/calls") return { status: 200, body: { calls: backend.calls() } };
    if (path === "/clients/tool/execute" && method === "POST") {
      return { status: 200, body: backend.httpTool(String(body.toolId), body.variables ?? {}, as) };
    }
    const table = /^\/clients\/autessadb\/([a-z-]+)$/.exec(path);
    if (table && method === "POST" && TABLE_ROUTES[table[1]]) {
      const r = backend.httpTable(`autessadb.query.${TABLE_ROUTES[table[1]]}`, body, as);
      if (r.ok) return { status: 200, body: r.data };
      return { status: r.status ?? 400, body: { errors: r.errors } };
    }
    const agent = /^\/clients\/agents\/([a-z-]+)$/.exec(path);
    if (agent?.[1] === "execute-create" && method === "POST") return { status: 200, body: { conversationId: backend.input.models === "autessa" ? `local-conversation-${++devConversations}` : "local-conversation" } };
    if (agent && method === "POST") {
      const text = String(body.message ?? body.text ?? body.input?.[0]?.content ?? "");
      const conversationId = typeof body.conversationId === "string" && body.conversationId !== "local-conversation" ? body.conversationId : void 0;
      const r = backend.agentReply(String(body.agentId ?? ""), text, conversationId);
      return r.success ? { status: 200, body: { text: r.content, content: r.content, conversationId: r.conversationId, output: [{ outputType: "TEXT", content: r.content }] } } : { status: 400, body: { errors: [r.error] } };
    }
    if (path === "/public/custom-apps-v2/credential" || path === "/public/custom-apps-v2/session/validate") {
      return { status: 200, body: { jwt: "local-dev", expiresAt: new Date(backend.now() + 36e5).toISOString(), valid: true } };
    }
    if (path.startsWith("/autessa_poweruser/") && method === "POST") {
      const r = backend.httpSdk(`poweruser.${path.slice("/autessa_poweruser/".length).split("/").join(".")}`, body, as);
      return r.ok ? { status: 200, body: r.data ?? {} } : { status: r.status ?? 400, body: r.body ?? { errors: r.errors } };
    }
    if (path.startsWith("/clients/") || path.startsWith("/public/custom-apps-v2/")) {
      return { status: 501, body: { errors: [`${path} isn't available in autessa-cdk dev.`] } };
    }
    return null;
  }
  function safeJson(text) {
    try {
      return JSON.parse(text);
    } catch {
      return {};
    }
  }
  var DEV_BAR = `<script>(function () {
  var realFetch = window.fetch.bind(window);
  // Calls an app builds against the real API come here instead.
  window.fetch = function (input, init) {
    var url = typeof input === 'string' ? input : input && input.url;
    if (typeof url === 'string') {
      var m = /^https:\\/\\/api[.a-z0-9-]*\\.autessa\\.com(\\/.*)$/.exec(url);
      if (m) input = typeof input === 'string' ? m[1] : new Request(m[1], input);
    }
    return realFetch(input, init);
  };
  // The bar lives in a shadow root, so the app's own CSS (select, label, button rules) can't restyle it.
  var BAR_CSS = [
    ':host{all:initial}',
    '.bar{position:fixed;z-index:2147483647;display:flex;gap:8px;align-items:center;padding:6px 10px 6px 4px;',
    'background:#111827;color:#f9fafb;font:13px/1.4 system-ui,-apple-system,"Segoe UI",sans-serif;border-radius:8px;',
    'box-shadow:0 4px 16px rgba(0,0,0,.3);user-select:none}',
    '.grip{all:unset;cursor:grab;color:#9ca3af;padding:4px 6px;border-radius:4px;font-size:14px;line-height:1;letter-spacing:-2px}',
    '.grip:hover,.grip:focus-visible{color:#f9fafb;background:#374151}',
    '.grip:focus-visible{outline:2px solid #a5b4fc;outline-offset:1px}',
    '.dragging .grip{cursor:grabbing}',
    'label{display:flex;align-items:center;gap:6px;color:#f9fafb;margin:0;font:inherit}',
    'select,button{font:inherit;color:#111827;background:#fff;border:1px solid #d1d5db;border-radius:6px;padding:3px 6px;margin:0}',
    'select{max-width:240px}',
    'option,optgroup{color:#111827;background:#fff}',
    'button{cursor:pointer}',
    'select:focus-visible,button:focus-visible{outline:2px solid #a5b4fc;outline-offset:1px}'
  ].join('');
  var POS_KEY = 'autessa-dev-bar-position';
  function savedPosition() {
    try { var p = JSON.parse(localStorage.getItem(POS_KEY) || 'null'); return p && typeof p.x === 'number' && typeof p.y === 'number' ? p : null; } catch (e) { return null; }
  }
  function savePosition(p) {
    try { if (p) localStorage.setItem(POS_KEY, JSON.stringify(p)); else localStorage.removeItem(POS_KEY); } catch (e) { /* storage off: position just isn't kept */ }
  }
  function start() {
    realFetch('/__autessa/state').then(function (r) { return r.json(); }).then(function (s) {
      var host = document.createElement('div');
      host.id = 'autessa-dev-bar';
      var root = host.attachShadow ? host.attachShadow({ mode: 'open' }) : host;
      var style = document.createElement('style');
      style.textContent = BAR_CSS;
      root.appendChild(style);
      var bar = document.createElement('div');
      bar.className = 'bar';
      bar.setAttribute('role', 'region');
      bar.setAttribute('aria-label', 'Local preview controls');
      var grip = document.createElement('button');
      grip.type = 'button';
      grip.className = 'grip';
      grip.textContent = '\u2807\u2807';
      grip.title = 'Drag to move. Arrow keys move it too. Double-click to put it back in the corner.';
      grip.setAttribute('aria-label', 'Move the preview bar');
      bar.appendChild(grip);
      // Where the bar sits: the bottom-right corner, or wherever it was last dragged (kept inside the window).
      function place(p) {
        if (!p) { bar.style.left = ''; bar.style.top = ''; bar.style.right = '12px'; bar.style.bottom = '12px'; return; }
        var w = bar.offsetWidth || 300, h = bar.offsetHeight || 40;
        var x = Math.max(4, Math.min(p.x, window.innerWidth - w - 4));
        var y = Math.max(4, Math.min(p.y, window.innerHeight - h - 4));
        bar.style.right = ''; bar.style.bottom = ''; bar.style.left = x + 'px'; bar.style.top = y + 'px';
        return { x: x, y: y };
      }
      function current() { var r = bar.getBoundingClientRect(); return { x: r.left, y: r.top }; }
      grip.addEventListener('pointerdown', function (e) {
        if (e.button !== 0) return;
        e.preventDefault();
        var start = current(), ox = e.clientX, oy = e.clientY;
        bar.classList.add('dragging');
        grip.setPointerCapture(e.pointerId);
        function move(ev) { place({ x: start.x + ev.clientX - ox, y: start.y + ev.clientY - oy }); }
        function up() {
          bar.classList.remove('dragging');
          grip.removeEventListener('pointermove', move);
          grip.removeEventListener('pointerup', up);
          grip.removeEventListener('pointercancel', up);
          savePosition(current());
        }
        grip.addEventListener('pointermove', move);
        grip.addEventListener('pointerup', up);
        grip.addEventListener('pointercancel', up);
      });
      grip.addEventListener('keydown', function (e) {
        var step = e.shiftKey ? 40 : 10, d = { ArrowLeft: [-step, 0], ArrowRight: [step, 0], ArrowUp: [0, -step], ArrowDown: [0, step] }[e.key];
        if (!d) return;
        e.preventDefault();
        var p = current();
        savePosition(place({ x: p.x + d[0], y: p.y + d[1] }));
      });
      grip.addEventListener('dblclick', function () { savePosition(null); place(null); });
      window.addEventListener('resize', function () { var p = savedPosition(); if (p) place(p); });
      var label = document.createElement('label');
      label.textContent = 'Local preview, signed in as';
      var select = document.createElement('select');
      var groups = {};
      s.actors.forEach(function (a) {
        var parent = select;
        if (a.group) {
          parent = groups[a.group];
          if (!parent) { parent = document.createElement('optgroup'); parent.label = a.group; select.appendChild(parent); groups[a.group] = parent; }
        }
        var o = document.createElement('option');
        o.value = a.id; o.textContent = a.label; o.selected = a.id === s.actor;
        parent.appendChild(o);
      });
      select.onchange = function () {
        realFetch('/__autessa/actor', { method: 'POST', body: JSON.stringify({ id: select.value }) }).then(function () { location.href = '/'; });
      };
      label.appendChild(select);
      var reset = document.createElement('button');
      reset.type = 'button';
      reset.textContent = 'Reset data';
      reset.onclick = function () { realFetch('/__autessa/reset', { method: 'POST' }).then(function () { location.reload(); }); };
      bar.appendChild(label);
      bar.appendChild(reset);
      root.appendChild(bar);
      document.body.appendChild(host);
      place(savedPosition());
    });
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start); else start();
})();</script>`;
  function withDevBar(html) {
    const at = html.search(/<head[^>]*>/i);
    if (at < 0) return DEV_BAR + html;
    const end = html.indexOf(">", at) + 1;
    return html.slice(0, end) + DEV_BAR + html.slice(end);
  }
  var DEV_LIBRARY_MARKER = ".autessa-dev";
  var DEV_AUTH = `
export function _postToVerifiedParent(_message: unknown): boolean {
  return false;
}
export function _verifiedParentOrigin(): string | null {
  return null;
}
const credential = async (): Promise<TemporaryCredential> => ({ jwt: 'local-dev', expiresAt: new Date(Date.now() + 3600000).toISOString() } as TemporaryCredential);
export const AuthService = {
  waitForInit: async (): Promise<void> => undefined,
  isReady: (): boolean => true,
  getTemporaryCredential: (_options?: { forceRefresh?: boolean }) => credential(),
  getPoweruserCredential: (_options?: { forceRefresh?: boolean }) => credential(),
  clearCache: (): void => undefined,
  getAppUserInfo: (): AppUserInfo | null => null,
  waitForAppUserInfo: async (): Promise<AppUserInfo | null> => null,
  canSignOut: (): boolean => false,
  signOut: async (): Promise<boolean> => false,
  deleteAccount: async (): Promise<boolean> => false,
};
`;
  function devLibrary(kit) {
    const out = {};
    for (const [path, text] of Object.entries(kit)) out[path] = text.split("{{AUTESSA_BASE_URL}}").join("");
    const types = (kit["services/auth.ts"] ?? "").match(/^export interface \w+ \{[\s\S]*?^\}$/gm) ?? [];
    out["services/auth.ts"] = `// Written by autessa-cdk dev for local builds. The platform writes the real file when it publishes.

${types.join("\n\n")}
${DEV_AUTH}`;
    return out;
  }

  // src/harness/core/cases.ts
  var FILE_KEYS = ["name", "clock", "as", "seed", "bank", "stubs", "models", "cases"];
  var CASE_KEYS = ["name", "clock", "seed", "bank", "stubs", "models", "run", "as", "inputs", "advance", "expect", "steps", "skip"];
  var STEP_KEYS = ["run", "inputs", "as", "advance", "clock", "seed", "expect"];
  var EXPECT_KEYS = ["ok", "response", "responseText", "error", "rows", "calls", "changes", "logs"];
  var STUB_KINDS = { llm: "llm", agents: "agent", http: "http", sms: "sms", email: "email", tools: "tool", sdk: "sdk", helpers: "helper" };
  function unknownKeys2(o, allowed, where) {
    for (const k of Object.keys(o ?? {})) {
      if (!allowed.includes(k)) throw new Error(`${where}: unknown key "${k}". Expected one of: ${allowed.join(", ")}.`);
    }
  }
  function mismatch(expected, actual, path) {
    if (expected && typeof expected === "object" && !Array.isArray(expected)) {
      if ("$any" in expected) return actual === void 0 ? `${path}: expected a value` : null;
      if ("$absent" in expected) return actual === void 0 || actual === null ? null : `${path}: expected nothing, got ${JSON.stringify(actual)}`;
      if ("$contains" in expected) return String(actual).includes(String(expected.$contains)) ? null : `${path}: expected text containing ${JSON.stringify(expected.$contains)}, got ${JSON.stringify(actual)}`;
      if ("$matches" in expected) return new RegExp(String(expected.$matches)).test(String(actual)) ? null : `${path}: expected a match for /${expected.$matches}/, got ${JSON.stringify(actual)}`;
      if ("$gte" in expected) return Number(actual) >= Number(expected.$gte) ? null : `${path}: expected at least ${expected.$gte}, got ${JSON.stringify(actual)}`;
      if ("$lte" in expected) return Number(actual) <= Number(expected.$lte) ? null : `${path}: expected at most ${expected.$lte}, got ${JSON.stringify(actual)}`;
      if (actual === null || typeof actual !== "object") return `${path}: expected an object, got ${JSON.stringify(actual)}`;
      for (const k of Object.keys(expected)) {
        const m = mismatch(expected[k], actual[k], `${path}.${k}`);
        if (m) return m;
      }
      return null;
    }
    if (Array.isArray(expected)) {
      if (!Array.isArray(actual)) return `${path}: expected a list, got ${JSON.stringify(actual)}`;
      if (actual.length !== expected.length) return `${path}: expected ${expected.length} items, got ${actual.length}`;
      for (let i = 0; i < expected.length; i++) {
        const m = mismatch(expected[i], actual[i], `${path}[${i}]`);
        if (m) return m;
      }
      return null;
    }
    return expected === actual || expected === null && actual === void 0 ? null : `${path}: expected ${JSON.stringify(expected)}, got ${JSON.stringify(actual)}`;
  }
  function checkList(list, spec, where, out) {
    if (Array.isArray(spec)) spec = { equals: spec };
    if (typeof spec === "number") spec = { count: spec };
    unknownKeys2(spec, ["count", "contains", "none", "equals", "where"], where);
    const rows = spec.where ? list.filter((r) => mismatch(spec.where, r, "") === null) : list;
    if (spec.count !== void 0 && rows.length !== spec.count) out.push(`${where}: expected ${spec.count}, got ${rows.length}`);
    for (const want of spec.contains ?? []) {
      if (!rows.some((r) => mismatch(want, r, "") === null)) out.push(`${where}: nothing matches ${JSON.stringify(want)}. Got ${JSON.stringify(rows).slice(0, 400)}`);
    }
    for (const not of spec.none ?? []) {
      if (rows.some((r) => mismatch(not, r, "") === null)) out.push(`${where}: expected nothing matching ${JSON.stringify(not)}`);
    }
    if (spec.equals) {
      const m = mismatch(spec.equals, rows, where);
      if (m) out.push(m);
    }
  }
  function checkExpect(b, r, e, out) {
    e = e ?? {};
    unknownKeys2(e, EXPECT_KEYS, "expect");
    const wantOk = e.ok ?? e.error === void 0;
    if (r.ok !== wantOk) out.push(wantOk ? `the tool failed: ${r.error}` : "expected the tool to fail, but it succeeded");
    if (e.error !== void 0) {
      const spec = typeof e.error === "string" ? { contains: e.error } : e.error;
      if (spec.category !== void 0 && spec.category !== r.errorCategory) out.push(`error category: expected ${spec.category}, got ${r.errorCategory}`);
      if (spec.contains !== void 0 && !String(r.error ?? "").includes(String(spec.contains))) out.push(`error: expected text containing ${JSON.stringify(spec.contains)}, got ${JSON.stringify(r.error)}`);
    }
    if (e.responseText !== void 0) {
      const m = mismatch(e.responseText, r.response, "responseText");
      if (m) out.push(m);
    }
    if (e.response !== void 0) {
      const m = mismatch(e.response, r.json === null ? r.response : r.json, "response");
      if (m) out.push(m);
    }
    for (const t of Object.keys(e.rows ?? {})) checkList(b.rows(t), e.rows[t], `rows.${t}`, out);
    for (const k of Object.keys(e.calls ?? {})) checkList(r.calls.filter((c) => c.kind === k), e.calls[k], `calls.${k}`, out);
    for (const t of Object.keys(e.changes ?? {})) {
      const want = e.changes[t];
      unknownKeys2(want, ["inserted", "updated", "deleted"], `changes.${t}`);
      const got = r.changes[t] ?? { inserted: [], updated: [], deleted: [] };
      for (const k of ["inserted", "updated", "deleted"]) {
        if (want[k] !== void 0) checkList(got[k], want[k], `changes.${t}.${k}`, out);
      }
    }
    if (e.logs !== void 0) {
      const needles = Array.isArray(e.logs) ? e.logs : [e.logs];
      for (const n of needles) if (!r.logs.some((l) => l.includes(String(n)))) out.push(`logs: nothing contains ${JSON.stringify(n)}`);
    }
  }
  function applyStubs(b, stubs, where) {
    unknownKeys2(stubs, Object.keys(STUB_KINDS), where);
    const add = (s) => {
      try {
        b.stub(s);
      } catch (e) {
        throw new Error(`${where}: ${e.message}`);
      }
    };
    for (const key of Object.keys(stubs ?? {})) {
      const kind = STUB_KINDS[key];
      const v = stubs[key];
      if (Array.isArray(v)) {
        for (const s of [...v].reverse()) add({ kind, ...s.when !== void 0 ? { when: s.when } : {}, ...s.times !== void 0 ? { times: s.times } : {}, reply: s.reply ?? s });
      } else if (key === "tools" || key === "agents" || key === "sdk" || key === "helpers") {
        const field = key === "tools" ? "tool" : key === "agents" ? "agent" : "path";
        for (const name of Object.keys(v)) add({ kind, when: { [field]: name }, reply: v[name] });
      } else {
        add({ kind, reply: v });
      }
    }
  }
  function seedAll(b, seed) {
    for (const t of Object.keys(seed ?? {})) b.seed(t, seed[t]);
  }
  function modelsOf(v, where) {
    if (v === void 0 || v === null) return void 0;
    if (v !== "stub" && v !== "autessa") throw new Error(`${where}: models must be "stub" or "autessa", not ${JSON.stringify(v)}.`);
    return v;
  }
  function runOne(b, s, as, models) {
    const name = String(s.run);
    const isTool = b.toolsByLogicalId.has(name) || [...b.toolsByLogicalId.values()].some((t) => t.name === name);
    if (isTool || !b.agents.has(name)) return b.run(name, s.inputs ?? {}, as === void 0 ? {} : { as });
    const message = typeof s.inputs === "string" ? s.inputs : s.inputs?.message;
    if (typeof message !== "string") throw new Error(`Running agent ${name} needs inputs.message: what the user says.`);
    return b.runAgent(name, message, { models: models ?? "stub", ...as === void 0 ? {} : { as } });
  }
  function step(b, s, fallbackAs, out, models) {
    if (s.clock !== void 0) b.setClock(s.clock);
    if (s.advance !== void 0) b.advance(s.advance);
    if (s.seed) seedAll(b, s.seed);
    if (s.run === void 0) throw new Error('A case or step needs "run": the tool or agent to run.');
    const as = s.as !== void 0 ? s.as : fallbackAs;
    const r = runOne(b, s, as, models);
    checkExpect(b, r, s.expect, out);
    if (out.length && r.unstubbed.length) out.push(`no stub answered: ${r.unstubbed.join("; ")}`);
    if (out.length) {
      const tail = r.logs.slice(-3);
      if (tail.length) out.push(`last logs:
      ${tail.join("\n      ")}`);
    }
  }
  function runCaseFile(b, doc, file, only) {
    const result = { file, name: String(doc?.name ?? file), cases: [] };
    try {
      unknownKeys2(doc, FILE_KEYS, file);
      if (!Array.isArray(doc.cases)) throw new Error(`${file}: needs a "cases" list.`);
    } catch (e) {
      result.cases.push({ name: "(file)", ok: false, failures: [e.message] });
      return result;
    }
    for (const c of doc.cases) {
      const name = String(c.name ?? `case ${result.cases.length + 1}`);
      if (c.skip || only && !name.includes(only)) continue;
      const failures = [];
      try {
        unknownKeys2(c, CASE_KEYS, `case "${name}"`);
        b.reset();
        if (doc.clock !== void 0) b.setClock(doc.clock);
        if (c.clock !== void 0) b.setClock(c.clock);
        seedAll(b, doc.seed);
        seedAll(b, c.seed);
        if (c.bank !== void 0) b.setBank(c.bank);
        else if (doc.bank !== void 0) b.setBank(doc.bank);
        applyStubs(b, doc.stubs, `${file} stubs`);
        applyStubs(b, c.stubs, `case "${name}" stubs`);
        b.snapshot();
        const as = c.as !== void 0 ? c.as : doc.as;
        const models = modelsOf(c.models, `case "${name}"`) ?? modelsOf(doc.models, file);
        if (c.steps) {
          for (const s of c.steps) {
            unknownKeys2(s, STEP_KEYS, `case "${name}" step`);
            step(b, s, as, failures, models);
            if (failures.length) break;
          }
        } else {
          step(b, { run: c.run, inputs: c.inputs, advance: c.advance, expect: c.expect }, as, failures, models);
        }
      } catch (e) {
        failures.push(e.message);
      }
      result.cases.push({ name, ok: failures.length === 0, failures });
    }
    return result;
  }
  function formatReport(results) {
    const lines = [];
    let passed = 0;
    let failed = 0;
    for (const f of results) {
      lines.push(f.name);
      for (const c of f.cases) {
        if (c.ok) passed++;
        else failed++;
        lines.push(`  ${c.ok ? "ok  " : "FAIL"} ${c.name}`);
        for (const m of c.failures) lines.push(`       ${m}`);
      }
    }
    lines.push("", `${passed} passed, ${failed} failed`);
    return lines.join("\n");
  }
  function allPassed(results) {
    return results.every((f) => f.cases.every((c) => c.ok));
  }

  // src/harness/core/firewall-settings.json
  var firewall_settings_default = {
    about: "GENERATED by scripts/generate.ts from openapi/autessa-openapi.json. Do not edit by hand.",
    settings: {
      agentFirewall: {
        type: "object",
        properties: {
          status: {
            enum: [
              "ON",
              "OFF"
            ]
          },
          ifACheckCantRun: {
            enum: [
              "ALLOW",
              "BLOCK_SENSITIVE_TOOLS",
              "BLOCK"
            ]
          },
          blockedResponseText: {
            type: "string",
            maxLength: 500
          },
          agentResponseChecks: {
            type: "object",
            properties: {
              secrets: {
                enum: [
                  "OFF",
                  "MONITOR",
                  "REDACT",
                  "BLOCK"
                ]
              },
              sensitiveData: {
                type: "object",
                properties: {
                  creditCard: {
                    enum: [
                      "OFF",
                      "MONITOR",
                      "REDACT",
                      "BLOCK"
                    ]
                  },
                  ssn: {
                    enum: [
                      "OFF",
                      "MONITOR",
                      "REDACT",
                      "BLOCK"
                    ]
                  },
                  bankAccount: {
                    enum: [
                      "OFF",
                      "MONITOR",
                      "REDACT",
                      "BLOCK"
                    ]
                  },
                  iban: {
                    enum: [
                      "OFF",
                      "MONITOR",
                      "REDACT",
                      "BLOCK"
                    ]
                  },
                  driversLicense: {
                    enum: [
                      "OFF",
                      "MONITOR",
                      "REDACT",
                      "BLOCK"
                    ]
                  },
                  email: {
                    enum: [
                      "OFF",
                      "MONITOR",
                      "REDACT",
                      "BLOCK"
                    ]
                  },
                  phone: {
                    enum: [
                      "OFF",
                      "MONITOR",
                      "REDACT",
                      "BLOCK"
                    ]
                  },
                  ipAddress: {
                    enum: [
                      "OFF",
                      "MONITOR",
                      "REDACT",
                      "BLOCK"
                    ]
                  }
                }
              },
              toolLeak: {
                enum: [
                  "OFF",
                  "MONITOR",
                  "REDACT",
                  "BLOCK"
                ]
              },
              policy: {
                type: "object",
                properties: {
                  rules: {
                    type: "array",
                    maxItems: 50,
                    items: {
                      type: "object",
                      properties: {
                        rule: {
                          type: "string",
                          maxLength: 500
                        },
                        action: {
                          enum: [
                            "OFF",
                            "MONITOR",
                            "BLOCK"
                          ]
                        }
                      }
                    }
                  }
                }
              }
            }
          },
          userInputs: {
            type: "object",
            properties: {
              promptInjection: {
                enum: [
                  "OFF",
                  "MONITOR",
                  "VERIFY_FIRST",
                  "WAIT_FOR_APPROVAL",
                  "BLOCK"
                ]
              },
              pressureTactics: {
                enum: [
                  "OFF",
                  "MONITOR",
                  "VERIFY_FIRST",
                  "WAIT_FOR_APPROVAL",
                  "BLOCK"
                ]
              },
              syntheticVoice: {
                enum: [
                  "OFF",
                  "MONITOR",
                  "VERIFY_FIRST",
                  "WAIT_FOR_APPROVAL",
                  "BLOCK"
                ]
              },
              callerId: {
                enum: [
                  "OFF",
                  "MONITOR",
                  "VERIFY_FIRST",
                  "WAIT_FOR_APPROVAL",
                  "BLOCK"
                ]
              },
              unusualBehavior: {
                enum: [
                  "OFF",
                  "MONITOR",
                  "VERIFY_FIRST",
                  "WAIT_FOR_APPROVAL",
                  "BLOCK"
                ]
              }
            }
          },
          tools: {
            type: "object",
            properties: {
              defaults: {
                type: "object",
                properties: {
                  returnsSensitiveData: {
                    enum: [
                      "YES",
                      "NO",
                      "UNKNOWN"
                    ]
                  },
                  permission: {
                    enum: [
                      "ALLOWED",
                      "VERIFY_FIRST",
                      "WAIT_FOR_APPROVAL",
                      "BLOCKED"
                    ]
                  },
                  verification: {
                    type: "object",
                    properties: {
                      methods: {
                        type: "array",
                        maxItems: 4,
                        items: {
                          enum: [
                            "AUTHENTICATOR_CODE",
                            "APPROVE_ON_PHONE",
                            "WORD_OF_THE_DAY",
                            "PASSPHRASE"
                          ]
                        }
                      },
                      verifiedForMinutes: {
                        type: [
                          "integer",
                          "string"
                        ],
                        minimum: 1,
                        maximum: 1440
                      }
                    }
                  },
                  toolCallChecks: {
                    type: "object",
                    properties: {
                      promptInjectionInResults: {
                        enum: [
                          "OFF",
                          "MONITOR",
                          "VERIFY_FIRST",
                          "WAIT_FOR_APPROVAL",
                          "BLOCK"
                        ]
                      },
                      secretsInToolCalls: {
                        enum: [
                          "OFF",
                          "MONITOR",
                          "REDACT",
                          "VERIFY_FIRST",
                          "WAIT_FOR_APPROVAL",
                          "BLOCK"
                        ]
                      },
                      sensitiveDataInToolCalls: {
                        type: "object",
                        properties: {
                          creditCard: {
                            enum: [
                              "OFF",
                              "MONITOR",
                              "REDACT",
                              "VERIFY_FIRST",
                              "WAIT_FOR_APPROVAL",
                              "BLOCK"
                            ]
                          },
                          ssn: {
                            enum: [
                              "OFF",
                              "MONITOR",
                              "REDACT",
                              "VERIFY_FIRST",
                              "WAIT_FOR_APPROVAL",
                              "BLOCK"
                            ]
                          },
                          bankAccount: {
                            enum: [
                              "OFF",
                              "MONITOR",
                              "REDACT",
                              "VERIFY_FIRST",
                              "WAIT_FOR_APPROVAL",
                              "BLOCK"
                            ]
                          },
                          iban: {
                            enum: [
                              "OFF",
                              "MONITOR",
                              "REDACT",
                              "VERIFY_FIRST",
                              "WAIT_FOR_APPROVAL",
                              "BLOCK"
                            ]
                          },
                          driversLicense: {
                            enum: [
                              "OFF",
                              "MONITOR",
                              "REDACT",
                              "VERIFY_FIRST",
                              "WAIT_FOR_APPROVAL",
                              "BLOCK"
                            ]
                          },
                          email: {
                            enum: [
                              "OFF",
                              "MONITOR",
                              "REDACT",
                              "VERIFY_FIRST",
                              "WAIT_FOR_APPROVAL",
                              "BLOCK"
                            ]
                          },
                          phone: {
                            enum: [
                              "OFF",
                              "MONITOR",
                              "REDACT",
                              "VERIFY_FIRST",
                              "WAIT_FOR_APPROVAL",
                              "BLOCK"
                            ]
                          },
                          ipAddress: {
                            enum: [
                              "OFF",
                              "MONITOR",
                              "REDACT",
                              "VERIFY_FIRST",
                              "WAIT_FOR_APPROVAL",
                              "BLOCK"
                            ]
                          }
                        }
                      }
                    }
                  },
                  descriptionChecks: {
                    type: "object",
                    properties: {
                      promptInjection: {
                        enum: [
                          "OFF",
                          "MONITOR",
                          "BLOCK"
                        ]
                      },
                      tooMuchAccess: {
                        enum: [
                          "OFF",
                          "MONITOR",
                          "BLOCK"
                        ]
                      }
                    }
                  }
                }
              },
              list: {
                type: "array",
                maxItems: 500,
                items: {
                  type: "object",
                  properties: {
                    returnsSensitiveData: {
                      enum: [
                        "YES",
                        "NO",
                        "UNKNOWN"
                      ]
                    },
                    permission: {
                      enum: [
                        "ALLOWED",
                        "VERIFY_FIRST",
                        "WAIT_FOR_APPROVAL",
                        "BLOCKED"
                      ]
                    },
                    verification: {
                      type: "object",
                      properties: {
                        methods: {
                          type: "array",
                          maxItems: 4,
                          items: {
                            enum: [
                              "AUTHENTICATOR_CODE",
                              "APPROVE_ON_PHONE",
                              "WORD_OF_THE_DAY",
                              "PASSPHRASE"
                            ]
                          }
                        },
                        verifiedForMinutes: {
                          type: [
                            "integer",
                            "string"
                          ],
                          minimum: 1,
                          maximum: 1440
                        }
                      }
                    },
                    toolCallChecks: {
                      type: "object",
                      properties: {
                        promptInjectionInResults: {
                          enum: [
                            "OFF",
                            "MONITOR",
                            "VERIFY_FIRST",
                            "WAIT_FOR_APPROVAL",
                            "BLOCK"
                          ]
                        },
                        secretsInToolCalls: {
                          enum: [
                            "OFF",
                            "MONITOR",
                            "REDACT",
                            "VERIFY_FIRST",
                            "WAIT_FOR_APPROVAL",
                            "BLOCK"
                          ]
                        },
                        sensitiveDataInToolCalls: {
                          type: "object",
                          properties: {
                            creditCard: {
                              enum: [
                                "OFF",
                                "MONITOR",
                                "REDACT",
                                "VERIFY_FIRST",
                                "WAIT_FOR_APPROVAL",
                                "BLOCK"
                              ]
                            },
                            ssn: {
                              enum: [
                                "OFF",
                                "MONITOR",
                                "REDACT",
                                "VERIFY_FIRST",
                                "WAIT_FOR_APPROVAL",
                                "BLOCK"
                              ]
                            },
                            bankAccount: {
                              enum: [
                                "OFF",
                                "MONITOR",
                                "REDACT",
                                "VERIFY_FIRST",
                                "WAIT_FOR_APPROVAL",
                                "BLOCK"
                              ]
                            },
                            iban: {
                              enum: [
                                "OFF",
                                "MONITOR",
                                "REDACT",
                                "VERIFY_FIRST",
                                "WAIT_FOR_APPROVAL",
                                "BLOCK"
                              ]
                            },
                            driversLicense: {
                              enum: [
                                "OFF",
                                "MONITOR",
                                "REDACT",
                                "VERIFY_FIRST",
                                "WAIT_FOR_APPROVAL",
                                "BLOCK"
                              ]
                            },
                            email: {
                              enum: [
                                "OFF",
                                "MONITOR",
                                "REDACT",
                                "VERIFY_FIRST",
                                "WAIT_FOR_APPROVAL",
                                "BLOCK"
                              ]
                            },
                            phone: {
                              enum: [
                                "OFF",
                                "MONITOR",
                                "REDACT",
                                "VERIFY_FIRST",
                                "WAIT_FOR_APPROVAL",
                                "BLOCK"
                              ]
                            },
                            ipAddress: {
                              enum: [
                                "OFF",
                                "MONITOR",
                                "REDACT",
                                "VERIFY_FIRST",
                                "WAIT_FOR_APPROVAL",
                                "BLOCK"
                              ]
                            }
                          }
                        }
                      }
                    },
                    descriptionChecks: {
                      type: "object",
                      properties: {
                        promptInjection: {
                          enum: [
                            "OFF",
                            "MONITOR",
                            "BLOCK"
                          ]
                        },
                        tooMuchAccess: {
                          enum: [
                            "OFF",
                            "MONITOR",
                            "BLOCK"
                          ]
                        }
                      }
                    },
                    tool: {
                      type: "string",
                      maxLength: 200
                    },
                    mcpServerId: {
                      type: "string",
                      maxLength: 100
                    },
                    mcpServer: {
                      type: "string",
                      maxLength: 200
                    },
                    recordPath: {
                      type: "string",
                      maxLength: 200
                    }
                  }
                }
              }
            }
          },
          data: {
            type: "object",
            properties: {
              sensitiveRecordLimits: {
                type: "array",
                maxItems: 100,
                items: {
                  type: "object",
                  properties: {
                    toolId: {
                      type: "string",
                      maxLength: 100
                    },
                    tool: {
                      type: "string",
                      maxLength: 200
                    },
                    mcpServerId: {
                      type: "string",
                      maxLength: 100
                    },
                    mcpServer: {
                      type: "string",
                      maxLength: 200
                    },
                    max: {
                      type: [
                        "integer",
                        "string"
                      ],
                      minimum: 0,
                      maximum: 1e6
                    },
                    scope: {
                      enum: [
                        "PERSON",
                        "CONVERSATION",
                        "AGENT"
                      ]
                    },
                    window: {
                      enum: [
                        "HOUR",
                        "DAY"
                      ]
                    },
                    action: {
                      enum: [
                        "MONITOR",
                        "VERIFY_FIRST",
                        "WAIT_FOR_APPROVAL",
                        "BLOCK"
                      ]
                    }
                  }
                }
              }
            }
          },
          destinations: {
            type: "object",
            properties: {
              websites: {
                type: "object",
                properties: {
                  allow: {
                    enum: [
                      "ANY",
                      "ONLY_LISTED",
                      "ALL_EXCEPT_LISTED"
                    ]
                  },
                  list: {
                    type: "array",
                    maxItems: 500,
                    items: {
                      type: "string",
                      maxLength: 253
                    }
                  },
                  ifNotAllowed: {
                    enum: [
                      "MONITOR",
                      "VERIFY_FIRST",
                      "WAIT_FOR_APPROVAL",
                      "BLOCK"
                    ]
                  }
                }
              },
              email: {
                type: "object",
                properties: {
                  allow: {
                    enum: [
                      "ANY",
                      "ONLY_LISTED",
                      "ALL_EXCEPT_LISTED"
                    ]
                  },
                  list: {
                    type: "array",
                    maxItems: 500,
                    items: {
                      type: "string",
                      maxLength: 320
                    }
                  },
                  ifNotAllowed: {
                    enum: [
                      "MONITOR",
                      "VERIFY_FIRST",
                      "WAIT_FOR_APPROVAL",
                      "BLOCK"
                    ]
                  }
                }
              },
              afterReadingSensitiveData: {
                enum: [
                  "OFF",
                  "MONITOR",
                  "VERIFY_FIRST",
                  "WAIT_FOR_APPROVAL",
                  "BLOCK"
                ]
              }
            }
          },
          aiJudge: {
            type: "object",
            properties: {
              status: {
                enum: [
                  "ON",
                  "OFF"
                ]
              },
              checks: {
                type: "array",
                maxItems: 4,
                items: {
                  enum: [
                    "promptInjection",
                    "promptInjectionInResults",
                    "promptInjectionInDescription",
                    "pressureTactics"
                  ]
                }
              }
            }
          },
          verification: {
            type: "object",
            properties: {
              skipMethods: {
                type: "array",
                maxItems: 4,
                items: {
                  enum: [
                    "AUTHENTICATOR_CODE",
                    "APPROVE_ON_PHONE",
                    "WORD_OF_THE_DAY",
                    "PASSPHRASE"
                  ]
                }
              }
            }
          }
        }
      },
      companyFirewallSettings: {
        type: "object",
        properties: {
          wordOfTheDay: {
            type: "object",
            properties: {
              status: {
                enum: [
                  "ON",
                  "OFF"
                ]
              },
              visibleTo: {
                type: "array",
                maxItems: 50,
                items: {
                  type: "string",
                  maxLength: 100
                }
              },
              timeZone: {
                type: "string",
                maxLength: 64
              },
              dailyReminder: {
                enum: [
                  "ON",
                  "OFF"
                ]
              },
              duressWord: {
                type: "object",
                properties: {
                  status: {
                    enum: [
                      "ON",
                      "OFF"
                    ]
                  },
                  alsoAlert: {
                    type: "array",
                    maxItems: 20,
                    items: {
                      type: "string",
                      maxLength: 254
                    }
                  }
                }
              }
            }
          },
          methods: {
            type: "array",
            maxItems: 4,
            items: {
              enum: [
                "AUTHENTICATOR_CODE",
                "APPROVE_ON_PHONE",
                "WORD_OF_THE_DAY",
                "PASSPHRASE"
              ]
            }
          },
          passphrase: {
            type: "string",
            maxLength: 100
          },
          verifiedForMinutes: {
            type: [
              "integer",
              "string"
            ],
            minimum: 1,
            maximum: 1440
          },
          maxAttempts: {
            type: [
              "integer",
              "string"
            ],
            minimum: 1,
            maximum: 10
          },
          lockoutMinutes: {
            type: [
              "integer",
              "string"
            ],
            minimum: 1,
            maximum: 1440
          },
          lockoutEnds: {
            enum: [
              "AFTER_TIME",
              "ADMIN_UNLOCKS"
            ]
          }
        }
      },
      authGate: {
        type: "object",
        properties: {
          status: {
            enum: [
              "ON",
              "OFF"
            ]
          },
          methods: {
            type: "array",
            maxItems: 5,
            items: {
              enum: [
                "AUTHENTICATOR_CODE",
                "APPROVE_ON_PHONE",
                "WORD_OF_THE_DAY",
                "PASSPHRASE",
                "APP_RECORD"
              ]
            }
          },
          passphrase: {
            type: "string",
            maxLength: 100
          },
          verifiedForMinutes: {
            type: [
              "integer",
              "string"
            ],
            minimum: 1,
            maximum: 1440
          },
          verifierToolId: {
            type: "string",
            maxLength: 100
          },
          verifyFields: {
            type: "array",
            maxItems: 4,
            items: {
              type: "object",
              properties: {
                name: {
                  type: "string",
                  maxLength: 64
                },
                prompt: {
                  type: "string",
                  maxLength: 1e3
                },
                minDigits: {
                  type: [
                    "integer",
                    "string"
                  ],
                  minimum: 1,
                  maximum: 32
                },
                maxDigits: {
                  type: [
                    "integer",
                    "string"
                  ],
                  minimum: 1,
                  maximum: 32
                }
              }
            }
          },
          subjectArg: {
            type: "string",
            maxLength: 200
          }
        }
      },
      disclosure: {
        type: "object",
        properties: {
          returnsSensitiveData: {
            enum: [
              "YES",
              "NO",
              "UNKNOWN"
            ]
          },
          countBy: {
            enum: [
              "CALL",
              "RESULT_ITEMS",
              "DISTINCT_VALUES"
            ]
          },
          recordPath: {
            type: "string",
            maxLength: 200
          },
          label: {
            type: "string",
            maxLength: 80
          }
        }
      },
      toolCallChecks: {
        type: "object",
        properties: {
          promptInjectionInResults: {
            enum: [
              "OFF",
              "MONITOR",
              "VERIFY_FIRST",
              "WAIT_FOR_APPROVAL",
              "BLOCK"
            ]
          },
          secretsInToolCalls: {
            enum: [
              "OFF",
              "MONITOR",
              "REDACT",
              "VERIFY_FIRST",
              "WAIT_FOR_APPROVAL",
              "BLOCK"
            ]
          },
          sensitiveDataInToolCalls: {
            type: "object",
            properties: {
              creditCard: {
                enum: [
                  "OFF",
                  "MONITOR",
                  "REDACT",
                  "VERIFY_FIRST",
                  "WAIT_FOR_APPROVAL",
                  "BLOCK"
                ]
              },
              ssn: {
                enum: [
                  "OFF",
                  "MONITOR",
                  "REDACT",
                  "VERIFY_FIRST",
                  "WAIT_FOR_APPROVAL",
                  "BLOCK"
                ]
              },
              bankAccount: {
                enum: [
                  "OFF",
                  "MONITOR",
                  "REDACT",
                  "VERIFY_FIRST",
                  "WAIT_FOR_APPROVAL",
                  "BLOCK"
                ]
              },
              iban: {
                enum: [
                  "OFF",
                  "MONITOR",
                  "REDACT",
                  "VERIFY_FIRST",
                  "WAIT_FOR_APPROVAL",
                  "BLOCK"
                ]
              },
              driversLicense: {
                enum: [
                  "OFF",
                  "MONITOR",
                  "REDACT",
                  "VERIFY_FIRST",
                  "WAIT_FOR_APPROVAL",
                  "BLOCK"
                ]
              },
              email: {
                enum: [
                  "OFF",
                  "MONITOR",
                  "REDACT",
                  "VERIFY_FIRST",
                  "WAIT_FOR_APPROVAL",
                  "BLOCK"
                ]
              },
              phone: {
                enum: [
                  "OFF",
                  "MONITOR",
                  "REDACT",
                  "VERIFY_FIRST",
                  "WAIT_FOR_APPROVAL",
                  "BLOCK"
                ]
              },
              ipAddress: {
                enum: [
                  "OFF",
                  "MONITOR",
                  "REDACT",
                  "VERIFY_FIRST",
                  "WAIT_FOR_APPROVAL",
                  "BLOCK"
                ]
              }
            }
          }
        }
      }
    }
  };

  // src/harness/core/firewall.ts
  var FIREWALL_SETTINGS = firewall_settings_default.settings;
  var PERMISSION = FIREWALL_SETTINGS.agentFirewall.properties["tools"].properties["defaults"].properties["permission"];
  var ON_OFF = FIREWALL_SETTINGS.agentFirewall.properties["status"];
  var has = (o, name) => Object.prototype.hasOwnProperty.call(o, name);
  var isObject = (v) => typeof v === "object" && v !== null && !Array.isArray(v);
  var isPlaceholder = (v) => typeof v === "string" && v.includes("{{");
  function choices(values) {
    return values.length === 1 ? values[0] : `${values.slice(0, -1).join(", ")} or ${values[values.length - 1]}`;
  }
  var COMPANY_VERIFICATION = ["methods", "passphrase", "verifiedForMinutes", "maxAttempts", "lockoutMinutes", "lockoutEnds"];
  var WHERE_TO_SET_IT = "How people verify is set for the whole company, in Company Firewall Settings. verification.skipMethods lists the ways that this agent doesn't use.";
  function settingProblems(schema, value, path = "", show = true) {
    if (value === void 0 || value === null || isPlaceholder(value)) return [];
    if (schema.properties) {
      if (!isObject(value)) return [`${path || "The settings"} must be an object.`];
      return Object.entries(value).flatMap(([name, v]) => {
        const at = path ? `${path}.${name}` : name;
        const known = has(schema.properties, name) ? schema.properties[name] : void 0;
        if (!known && path === "verification" && COMPANY_VERIFICATION.includes(name)) return [`"${at}" isn't a setting. ${WHERE_TO_SET_IT}`];
        if (!known) return [`"${at}" isn't a setting. ${path ? `${path} has ` : "The settings are "}${Object.keys(schema.properties).join(", ")}.`];
        return settingProblems(known, v, at, show);
      });
    }
    if (schema.enum) {
      if (typeof value !== "string") return [`${path} must be ${choices(schema.enum)}.`];
      return schema.enum.includes(value) ? [] : [`${path} must be ${choices(schema.enum)}${show ? `, not "${value}"` : ""}.`];
    }
    if (schema.items) {
      if (!Array.isArray(value)) return [`${path} must be a list.`];
      const max = schema.maxItems ?? Infinity;
      const tooMany = value.length > max ? [`${path} can have at most ${max} entries.`] : [];
      return [...tooMany, ...value.slice(0, max).flatMap((v, i) => settingProblems(schema.items, v, `${path}[${i}]`, show))];
    }
    if (schema.minimum !== void 0) {
      if (!Number.isInteger(value)) return [`${path} must be a whole number.`];
      return value < schema.minimum || value > schema.maximum ? [`${path} must be ${schema.minimum} to ${schema.maximum}.`] : [];
    }
    if (schema.type === "string") {
      if (typeof value !== "string") return [`${path} must be text.`];
      if (!value.trim()) return [`${path} can't be empty.`];
      return value.length > schema.maxLength ? [`${path} can be at most ${schema.maxLength} characters.`] : [];
    }
    return [];
  }
  var FIREWALL_POLICY_GONE = "Firewall policies are gone: each agent has its own firewall config. Set it on the agent, for example firewall: { userInputs: { promptInjection: 'BLOCK' } }.";
  var OLD_TOOL_SETTINGS = [
    ["authGate", "enabled", "status"],
    ["authGate", "freshnessMinutes", "verifiedForMinutes"],
    ["authGate", "passphraseId", "passphrase"],
    ["disclosure", "path", "recordPath"],
    ["disclosure", "sensitive", "returnsSensitiveData"]
  ];
  var OLD_METHODS = { TOTP: "AUTHENTICATOR_CODE", PUSH_APPROVE: "APPROVE_ON_PHONE", WORD_OF_DAY: "WORD_OF_THE_DAY" };
  function oldToolSettings(tool) {
    const names = (of) => OLD_TOOL_SETTINGS.filter(([block, old2]) => block === of && isObject(tool?.[block]) && old2 in tool[block]).map(([block, old2, now]) => `${block}.${old2} is now ${block}.${now}`);
    const methods = Array.isArray(tool?.authGate?.methods) ? tool.authGate.methods : [];
    const old = methods.filter((m) => typeof m === "string" && has(OLD_METHODS, m)).map((m) => `the method ${m} is now ${OLD_METHODS[m]}`);
    return [...names("authGate"), ...old, ...names("disclosure")];
  }
  function toolSettingProblems(tool) {
    const old = oldToolSettings(tool);
    if (old.length) return [`has settings with their old names: ${old.join(", ")}. On and off are ON and OFF, and returnsSensitiveData is YES, NO or UNKNOWN.`];
    return ["disclosure", "authGate", "toolCallChecks"].flatMap((block) => settingProblems(FIREWALL_SETTINGS[block], tool?.[block], block));
  }
  function approvals(value, path) {
    if (Array.isArray(value)) return value.flatMap((v, i) => approvals(v, `${path}[${i}]`));
    if (isObject(value)) return Object.entries(value).flatMap(([k, v]) => approvals(v, path ? `${path}.${k}` : k));
    const written = /\.list\[\d+\]$|\.(rule|tool|mcpServer|recordPath|passphrase)$|^blockedResponseText$/.test(path);
    return value === "WAIT_FOR_APPROVAL" && !written ? [path] : [];
  }
  function firewallConfigProblems(config, external) {
    if (typeof config === "string" || isObject(config) && "policy" in config) return [FIREWALL_POLICY_GONE];
    const problems = settingProblems(FIREWALL_SETTINGS.agentFirewall, config);
    if (problems.length || !isObject(config)) return problems;
    if (external) {
      for (const at of approvals(config, "")) {
        problems.push(`${at} can't be WAIT_FOR_APPROVAL on an external agent, because approving needs a company admin who signs in to Autessa. Use VERIFY_FIRST or ${at.endsWith("permission") ? "BLOCKED" : "BLOCK"}.`);
      }
    }
    const list = config["tools"]?.list;
    (Array.isArray(list) ? list : []).forEach((t, i) => {
      if (!isObject(t)) return;
      const at = `tools.list[${i}]`;
      if (t["tool"] === void 0) problems.push(`${at}.tool is needed: the tool's name.`);
      if (external && t["mcpServerId"] !== void 0) problems.push(`${at}.mcpServerId is for an Autessa agent. Use mcpServer, the server's name in the app.`);
      if (!external && t["mcpServer"] !== void 0) problems.push(`${at}.mcpServer is for an external agent. Use mcpServerId, the ID of the server in Autessa.`);
      else if (!external && t["mcpServerId"] === void 0) {
        problems.push(`${at}.mcpServerId is needed: two servers can use the same tool name. A tool that was added to Autessa is set up in its own config instead.`);
      }
    });
    const limits = config["data"]?.sensitiveRecordLimits;
    (external && Array.isArray(limits) ? limits : []).forEach((l, i) => {
      if (isObject(l) && l["toolId"] !== void 0) problems.push(`data.sensitiveRecordLimits[${i}].toolId is for an Autessa agent. Use tool, the name the app calls the tool by.`);
    });
    return problems;
  }
  function firewallReferences(config) {
    const c = isObject(config) ? config : {};
    const entries = [c["tools"]?.list, c["data"]?.sensitiveRecordLimits].flatMap((list) => Array.isArray(list) ? list : []).filter(isObject);
    const named = (field) => [...new Set(entries.map((e) => e[field]).filter((x) => typeof x === "string" && !isPlaceholder(x)))];
    return { tools: named("toolId"), mcpServers: named("mcpServerId") };
  }
  function companyFirewallProblems(value) {
    if (isObject(value) && "passphrases" in value) {
      return ["passphrases never go in a project. Add one in Company Firewall Settings or with an API key, and give its name here, with passphrase."];
    }
    const problems = settingProblems(FIREWALL_SETTINGS.companyFirewallSettings, value, "", false);
    const methods = isObject(value) ? value["methods"] : void 0;
    if (problems.length || !Array.isArray(methods)) return problems;
    const known = methods.filter((m) => typeof m === "string" && !isPlaceholder(m));
    return [...new Set(known.filter((m, i) => known.indexOf(m) !== i))].map((m) => `${m} is in methods twice.`);
  }
  function firewallProblems(manifest) {
    const out = [];
    const res = manifest?.resources ?? {};
    const kindOf = /* @__PURE__ */ new Map();
    for (const [kind, list] of Object.entries(res)) for (const r of list ?? []) kindOf.set(String(r?.logicalId), kind);
    const say = (where, problems) => problems.forEach((p) => void out.push(`${where}${p}`));
    if (manifest?.firewallPolicies?.length) out.push(FIREWALL_POLICY_GONE);
    const names = /* @__PURE__ */ new Map();
    for (const a of res["agents"] ?? []) {
      const where = `Agent "${String(a.logicalId)}"`;
      if (a.firewallPolicy !== void 0 && a.firewallPolicy !== null) out.push(`${where}: ${FIREWALL_POLICY_GONE}`);
      if (typeof a.agent?.name === "string") names.set(a.agent.name.toLowerCase(), String(a.logicalId));
      if (Array.isArray(a.agent?.tools)) a.agent.tools.forEach((t, i) => say(`${where}: `, settingProblems(PERMISSION, t?.permission, `tools[${i}].permission`)));
      say(`${where}: `, settingProblems(ON_OFF, a.agent?.voiceConfig?.voiceWatermark, "voiceConfig.voiceWatermark"));
      if (a.firewall === void 0 || a.firewall === null) continue;
      const problems = firewallConfigProblems(a.firewall, false);
      say(`${where}, firewall: `, problems);
      if (problems.length) continue;
      const named = firewallReferences(a.firewall);
      for (const id of named.tools) if (kindOf.get(id) !== "tools") out.push(`${where}, firewall: toolId "${id}" isn't a tool in the project.`);
      for (const id of named.mcpServers) if (kindOf.get(id) !== "mcpServers") out.push(`${where}, firewall: mcpServerId "${id}" isn't an MCP server in the project.`);
    }
    for (const m of res["managers"] ?? []) {
      const where = `Multi-Agent "${String(m.logicalId)}"`;
      say(`${where}: `, settingProblems(ON_OFF, m.manager?.voiceConfig?.voiceWatermark, "voiceConfig.voiceWatermark"));
      if (m.firewall !== void 0) out.push(`${where} can't have a firewall. A Multi-Agent uses the firewall configs of its agents.`);
    }
    for (const t of res["tools"] ?? []) {
      const problems = toolSettingProblems(t.tool ?? {});
      say(`Tool "${String(t.logicalId)}"${problems[0]?.startsWith("has settings") ? " " : ": "}`, problems);
    }
    const external = /* @__PURE__ */ new Map();
    for (const a of res["externalAgents"] ?? []) {
      const id = String(a.logicalId);
      const where = `External agent "${id}"`;
      for (const field of Object.keys(a)) {
        if (["logicalId", "name", "firewall"].includes(field)) continue;
        out.push(`${where} has no "${field}".${field === "firewallId" ? ` Autessa makes the firewallId. Use {{ref:${id}}} where you need it.` : ""}`);
      }
      const name = a.name === void 0 ? id : a.name;
      if (typeof name !== "string" || !name.trim() || name.length > 120) out.push(`${where}: name must be 1 to 120 characters.`);
      else {
        const key = name.trim().toLowerCase();
        if (external.has(key)) out.push(`External agents "${external.get(key)}" and "${id}" are both named "${name}". Give each its own name.`);
        if (names.has(key)) out.push(`External agent "${id}" has the same name as the agent "${names.get(key)}". Give it another name.`);
        external.set(key, id);
      }
      say(`${where}, firewall: `, firewallConfigProblems(a.firewall, true));
    }
    const global = res["companyFirewallSettings"] ?? [];
    if (global.length > 1) out.push("A project can have one companyFirewallSettings entry: a company has one set of them.");
    for (const g of global) say(`Company Firewall Settings "${String(g.logicalId)}": `, companyFirewallProblems(g.settings));
    for (const p of res["phoneNumbers"] ?? []) {
      const ext = p.routing?.externalAgent;
      const where = `PhoneNumber "${String(p.logicalId)}": routing.externalAgent`;
      if (ext?.firewall === true) out.push(`${where}.firewall is gone. Set firewallId instead: the external agent whose firewall config checks the calls, such as {{ref:VoiceBot}}.`);
      const ref = typeof ext?.firewallId === "string" ? /\{\{\s*ref:([A-Za-z][A-Za-z0-9_.-]*)\s*\}\}/.exec(ext.firewallId)?.[1] : void 0;
      if (ref !== void 0 && kindOf.get(ref) !== "externalAgents") out.push(`${where}.firewallId names {{ref:${ref}}}, which isn't an external agent in the project.`);
    }
    return out;
  }

  // src/harness/core/checks.ts
  var MAX_RESOURCES = 1500;
  var DEFAULT_MAX_TOOLS = 200;
  var LOGICAL_ID = /^[A-Za-z][A-Za-z0-9_.-]{0,99}$/;
  var TABLE_NAME = /^[A-Za-z][A-Za-z0-9_]*$/;
  var REF = /\{\{\s*ref:([A-Za-z][A-Za-z0-9_.-]*)\s*\}\}/g;
  var SECRET = /\{\{\s*secret:([A-Za-z][A-Za-z0-9_.-]{0,99})\s*\}\}/g;
  var VARIABLE = /\{\{\s*([A-Za-z_][A-Za-z0-9_.-]*)\s*\}\}/g;
  var SECRET_CALL = /\bsecrets\.(?:ref|verifyHmacSha256|verifyHmac|hmac|signJwtHs256)\(\s*(['"])([^'"]+)\1/g;
  var LITERAL_TOOL = /\btools\.invokeById\(\s*(['"])(?!\{\{)([^'"]+)\1/g;
  var METRIC_CALL = /\bmetrics\.(?:count|gauge)\(\s*(['"])([A-Za-z][A-Za-z0-9_]*)\1/g;
  var BUILT_IN_COLUMNS = ["id", "created_at", "updated_at"];
  var LEVELS = ["VIEW", "READ", "USE", "WRITE", "EDIT", "PUBLISH", "ADMIN", "REVEAL"];
  var TEXT_TYPES = ["SHORT_TEXT", "LONG_TEXT", "ULTRA_LONG_TEXT"];
  var REFERENCE_FIELDS = {
    tableId: ["tables"],
    toolId: ["tools"],
    agentId: ["agents"],
    managerId: ["managers"],
    agentRef: ["agents"],
    verifierToolId: ["tools"],
    targetRef: ["tools", "agents", "managers"],
    autessaDbTableRef: ["tables"],
    mcpServerRef: ["mcpServers"]
  };
  function globalCall(name) {
    return new RegExp(`(?<![\\w$.])${name}\\s*\\(|\\bglobalThis\\s*(?:\\?\\.|\\.)\\s*${name}\\s*\\(|\\bglobalThis\\s*\\[\\s*(['"\`])${name}\\1\\s*\\]\\s*\\(`);
  }
  var BROWSER_APIS = [
    [globalCall("fetch"), "fetch"],
    [globalCall("setTimeout"), "setTimeout"],
    [globalCall("setInterval"), "setInterval"],
    [globalCall("require"), "require"],
    [/(?<![\w$.])process\.env\b/, "process"]
  ];
  function stripComments(text) {
    return text.replace(/\/\*[\s\S]*?\*\//g, "").replace(/(^|[^:'"])\/\/.*$/gm, "$1");
  }
  function matchAll(re, text) {
    const out = [];
    const r = new RegExp(re.source, re.flags);
    for (let m = r.exec(text); m; m = r.exec(text)) out.push(m);
    return out;
  }
  function checkManifest(input) {
    const errors = [];
    const warnings = [];
    const error = (code, message) => void errors.push({ code, message });
    const warn = (code, message) => void warnings.push({ code, message });
    const m = input.manifest;
    const res = m.resources ?? {};
    const kindOf = /* @__PURE__ */ new Map();
    const counts = {};
    if (m.schemaVersion !== 2) error("SCHEMA_VERSION", `The manifest is schemaVersion ${String(m.schemaVersion)}; the deploy API needs 2.`);
    let total = 0;
    const register = (id, kind) => {
      if (typeof id !== "string" || !LOGICAL_ID.test(id)) {
        error("BAD_LOGICAL_ID", `${kind}: "${String(id)}" isn't a valid logicalId. Start with a letter; use letters, numbers, ".", "_" and "-".`);
        return;
      }
      if (kindOf.has(id)) error("DUPLICATE_LOGICAL_ID", `logicalId "${id}" is used more than once.`);
      kindOf.set(id, kind);
    };
    for (const kind of Object.keys(res)) {
      for (const r of res[kind] ?? []) {
        register(r.logicalId, kind);
        total++;
      }
      counts[kind] = (res[kind] ?? []).length;
    }
    for (const a of m.apps ?? []) register(a.logicalId, "apps");
    if ((m.apps ?? []).length) counts["apps"] = m.apps.length;
    for (const r of m.permissions?.roles ?? []) register(r.logicalId, "roles");
    for (const t of m.permissions?.teams ?? []) register(t.logicalId, "teams");
    if (total > MAX_RESOURCES) error("TOO_MANY_RESOURCES", `A project can have at most ${MAX_RESOURCES} resources; this one has ${total}. Combine some, or split the project into two.`);
    const maxTools = input.maxTools ?? DEFAULT_MAX_TOOLS;
    const toolCount = (res.tools ?? []).length;
    if (toolCount > maxTools) error("TOOL_LIMIT", `This project has ${toolCount} tools, and the limit is ${maxTools}. Use fewer tools, or ask Autessa to raise your company's limit. If it is already higher, set limits.maxTools on the stage.`);
    else if (toolCount >= maxTools * 0.9) warn("TOOL_LIMIT", `This project has ${toolCount} tools, close to the limit of ${maxTools}. Tools already in the tenant count too.`);
    const columnsOf = /* @__PURE__ */ new Map();
    for (const t of res.tables ?? []) {
      const id = String(t.logicalId);
      const schema = t.schema ?? {};
      const columns = schema.columnDefinitions ?? t.columns ?? [];
      columnsOf.set(id, columns);
      const nameOf = (c) => String(c.columnName ?? c.name);
      if (schema.tableName && !TABLE_NAME.test(String(schema.tableName))) error("BAD_TABLE_NAME", `Table "${id}": the name "${schema.tableName}" must start with a letter and use only letters, numbers and underscores.`);
      if (Array.isArray(t.seedData) && t.seedData.length) error("SEED_DATA", `Table "${id}": seedData isn't loaded by a deploy, so these rows would never appear. Remove it, and load the rows with a tool.`);
      for (const index of schema.indexes ?? []) {
        const list = index.columns ?? [];
        const missing = list.find((name) => !BUILT_IN_COLUMNS.includes(name) && !columns.some((c) => nameOf(c) === name));
        if (!list.length) error("BAD_INDEX", `Table "${id}": an index must name at least one column.`);
        else if (new Set(list).size !== list.length) error("BAD_INDEX", `Table "${id}": the index on "${list.join(", ")}" names a column twice.`);
        else if (missing !== void 0) error("BAD_INDEX", `Table "${id}": the index names "${missing}", which is not one of its columns.`);
      }
      for (const trigger of schema.dbTriggers ?? []) {
        const toolId = trigger.invokeToolActionConfig?.toolExecutionRequest?.toolId;
        if (toolId !== void 0 && kindOf.get(String(toolId)) !== "tools") error("BAD_REFERENCE", `Table "${id}": trigger "${String(trigger.triggerName)}" runs "${String(toolId)}", which is not a project tool.`);
      }
    }
    const secretNames = new Set((res.secretRefs ?? []).map((s) => String(s.name)));
    const sealedByDeploy = new Set((res.appKeys ?? []).map((k) => String(k.secretName)));
    const secretIds = new Set([...res.secretRefs ?? [], ...res.appKeys ?? []].map((s) => String(s.logicalId)));
    const checkRefs = (where, text2) => {
      for (const r of matchAll(REF, text2)) {
        if (!kindOf.has(r[1])) error("BAD_REFERENCE", `${where} names {{ref:${r[1]}}}, which is not in the project.`);
      }
      for (const s of matchAll(SECRET, text2)) {
        if (!secretIds.has(s[1])) error("MISSING_SECRET", `${where} names {{secret:${s[1]}}}, which is not a SecretRef in the project.`);
      }
    };
    const walkRefs = (where, v) => {
      if (Array.isArray(v)) v.forEach((x) => walkRefs(where, x));
      else if (v && typeof v === "object") {
        for (const k of Object.keys(v)) {
          const kinds = REFERENCE_FIELDS[k];
          const x = v[k];
          if (kinds && typeof x === "string" && x !== "" && !x.includes("{{") && !x.includes("@@{") && !kinds.includes(kindOf.get(x) ?? "")) {
            error(k.startsWith("table") || k.endsWith("TableRef") ? "UNDECLARED_TABLE" : "BAD_REFERENCE", `${where}: ${k} "${x}" is not a ${kinds.join(" or ").replace(/s\b/g, "")} in the project.`);
          }
          walkRefs(where, x);
        }
      }
    };
    const usedSecrets = /* @__PURE__ */ new Set();
    const metricNames = new Set((res.metrics ?? []).map((x) => String(x.name ?? x.logicalId)));
    for (const t of res.tools ?? []) {
      const id = String(t.logicalId);
      const where = `Tool "${id}"`;
      const config = t.tool?.toolConfig;
      checkRefs(where, JSON.stringify(t));
      walkRefs(where, config?.config ?? {});
      const gate = t.tool?.authGate;
      if (gate) {
        walkRefs(where, gate);
        if (gate.status === "ON" && (gate.methods ?? []).includes("APP_RECORD") && (!gate.verifierToolId || !(gate.verifyFields ?? []).length)) {
          error("BAD_GATE", `${where}: an APP_RECORD gate needs verifierToolId and verifyFields.`);
        }
      }
      const hash = t.source?.hash;
      const inline = typeof config?.config?.script === "string" ? config.config.script : void 0;
      if (hash === void 0 && inline === void 0 && !config?.toolType) {
        error("EMPTY_TOOL", `${where} has no source and no tool type, so there is nothing to run.`);
        continue;
      }
      const source = hash !== void 0 ? input.sources[hash] : inline;
      if (hash !== void 0 && source === void 0) {
        error("MISSING_SOURCE", `${where}: its source file ${String(t.source?.path)} is missing.`);
        continue;
      }
      if (source === void 0) continue;
      checkRefs(where, source);
      const parsed = input.parse(wrapScript(source.replace(REF, "ref").replace(SECRET, "secret")));
      if (parsed) error("SCRIPT_SYNTAX", `${where}: ${parsed}`);
      const code = stripComments(source);
      if (/\btools\.invoke\s*\(/.test(code)) error("UNKNOWN_HELPER", `${where} calls tools.invoke, which AutessaScript doesn't have. Use tools.invokeById("{{ref:<tool>}}", ...).`);
      for (const [re, name] of BROWSER_APIS) if (re.test(code)) error("SANDBOX", `${where} uses ${name}, which doesn't exist in AutessaScript, so it fails with a ReferenceError. HTTP goes through api.*.`);
      if (/^\s*await\s/m.test(code)) error("SANDBOX", `${where} uses top-level await. Scripts are synchronous.`);
      const seen = /* @__PURE__ */ new Set();
      for (const u of findUnknownSdkUses(source)) {
        if (seen.has(u.path)) continue;
        seen.add(u.path);
        error("UNKNOWN_SDK_METHOD", `${where} (${hash !== void 0 && t.source?.path ? `${String(t.source.path)}, ` : ""}line ${u.line}): ${u.message}`);
      }
      for (const s of matchAll(SECRET_CALL, code)) {
        usedSecrets.add(s[2]);
        if (!s[2].includes("{{") && !secretNames.has(s[2]) && !sealedByDeploy.has(s[2])) error("MISSING_SECRET", `${where} uses secret "${s[2]}", which no SecretRef in the project names.`);
      }
      for (const name of new Set(matchAll(METRIC_CALL, code).map((x) => x[2]))) {
        if (!metricNames.has(name)) warn("UNDECLARED_METRIC", `${where} sends metric "${name}", which the project doesn't declare, so it isn't kept. Add a Metric named "${name}".`);
      }
      for (const l of matchAll(LITERAL_TOOL, code)) warn("HARD_CODED_ID", `${where} hard-codes tool id "${l[2]}". Ids differ per tenant; use {{ref:<tool>}}.`);
      if (!/\bresponse\.setResponse\s*\(/.test(source) && !/\bmain\s*\(/.test(code.replace(/function\s+main\s*\(/g, ""))) warn("NO_RESPONSE", `${where} never calls response.setResponse, so it returns nothing.`);
    }
    for (const kind of ["agents", "managers", "scheduledEvents", "webhooks"]) {
      for (const r of res[kind] ?? []) {
        const where = `${kind} "${String(r.logicalId)}"`;
        checkRefs(where, JSON.stringify(r));
        walkRefs(where, kind === "agents" || kind === "managers" ? { autessaDbTableRef: r.autessaDbTableRef, mcpServerRef: r.mcpServerRef, targetRef: r.targetRef } : { targetRef: r.targetRef });
        for (const list of [r.toolRefs ?? [], r.agentRefs ?? []]) {
          for (const ref of list) if (!kindOf.has(ref)) error("BAD_REFERENCE", `${where} names "${ref}", which is not in the project.`);
        }
      }
    }
    const toolsById = new Map((res.tools ?? []).map((t) => [String(t.logicalId), t]));
    for (const a of res.agents ?? []) {
      const where = `Agent "${String(a.logicalId)}"`;
      const s = a.agent ?? {};
      if (!String(s.agentInstructions ?? s.instructions ?? "").trim()) warn("NO_INSTRUCTIONS", `${where} has no instructions, so it runs without instructions of its own.`);
      if (s.maxIterations !== void 0 && !(Number.isInteger(s.maxIterations) && s.maxIterations > 0)) error("BAD_AGENT", `${where}: maxIterations must be a whole number above 0, not ${JSON.stringify(s.maxIterations)}.`);
      for (const ref of a.toolRefs ?? []) {
        const t = toolsById.get(ref);
        if (t && !String(t.tool?.description ?? "").trim()) warn("TOOL_NO_DESCRIPTION", `Tool "${ref}" has no description, so ${where} can't tell when to use it.`);
      }
      const table = a.autessaDbTableRef;
      const columns = table ? columnsOf.get(table) : void 0;
      if (columns && !columns.some((c) => TEXT_TYPES.includes(String(c.columnType ?? c.type)))) {
        error("NO_SEARCH_COLUMN", `Agent "${String(a.logicalId)}" searches table "${table}", which has no text column to search.`);
      }
    }
    for (const k of res.appKeys ?? []) {
      const where = `App key "${String(k.logicalId)}"`;
      if (Object.keys(k).some((f) => ["value", "key", "secret"].includes(f))) error("BAD_APP_KEY", `${where}: key values never go in the manifest. Deploy makes the key.`);
      if (secretNames.has(String(k.secretName))) error("BAD_APP_KEY", `${where}: the deploy makes the Secret "${String(k.secretName)}", so it can't also be a SecretRef.`);
      for (const tool of k.boundTools ?? []) if (kindOf.get(String(tool)) !== "tools") error("BAD_REFERENCE", `${where}: boundTools names "${String(tool)}", which is not a project tool.`);
      for (const s of k.scopes ?? []) {
        const kind = kindOf.get(String(s.ref));
        if (!["tables", "tools", "agents", "managers"].includes(kind ?? "")) error("BAD_REFERENCE", `${where}: "${String(s.ref)}" is not a project table, tool, agent or manager.`);
        else if (kind === "tables" && !(s.operations ?? []).length) error("BAD_APP_KEY", `${where}: table "${String(s.ref)}" needs its operations, like ["READ"].`);
      }
    }
    for (const u of res.upgradeSteps ?? []) {
      if (kindOf.get(String(u.tool)) !== "tools") error("BAD_REFERENCE", `Upgrade step "${String(u.logicalId)}": "${String(u.tool)}" is not a project tool.`);
    }
    const names = (where, kind, called, ids) => {
      for (const id of ids) if (id !== void 0 && kindOf.get(String(id)) !== kind) error("BAD_REFERENCE", `${where}: "${String(id)}" is not a project ${called}.`);
    };
    const hasColumns = (where, table, used) => {
      const known = new Set((columnsOf.get(table) ?? []).map((c) => String(c.columnName ?? c.name)));
      for (const name of used) if (known.size && !known.has(name)) error("BAD_COLUMN", `${where}: column "${name}" is not on table "${table}".`);
    };
    const onePerTable = (entries, what) => {
      const seen = /* @__PURE__ */ new Set();
      for (const e of entries) {
        if (seen.has(String(e.table))) error("TWICE", `The table "${String(e.table)}" has two ${what}.`);
        seen.add(String(e.table));
      }
    };
    for (const c of res.liveCounts ?? []) {
      const where = `Live count "${String(c.logicalId)}"`;
      names(where, "tables", "table", [c.table]);
      hasColumns(where, String(c.table), (c.columns ?? []).map((x) => String(x.column ?? x)));
    }
    for (const c of res.changeLogs ?? []) {
      const where = `Change log "${String(c.logicalId)}"`;
      names(where, "tables", "table", [c.table]);
      hasColumns(where, String(c.table), c.columns ?? []);
    }
    onePerTable(res.changeLogs ?? [], "change logs");
    const archivedInto = /* @__PURE__ */ new Set();
    for (const a of res.archives ?? []) {
      const where = `Archive "${String(a.logicalId)}"`;
      if (a.source?.table !== void 0) names(where, "tables", "table", [a.source.table]);
      else names(where, "changeLogs", "change log", [a.source?.changeLog]);
      names(where, "tables", "table", [a.analyticsTable]);
      if (archivedInto.has(String(a.analyticsTable))) error("TWICE", `${where}: another archive copies into "${String(a.analyticsTable)}".`);
      archivedInto.add(String(a.analyticsTable));
    }
    for (const b of res.bucketFeeds ?? []) {
      const where = `Bucket feed "${String(b.logicalId)}"`;
      names(where, "workQueues", "work queue", [b.queue]);
      names(where, "tools", "tool", [b.tool, ...b.fileTools ?? [], ...b.connectionTools ?? []]);
    }
    for (const c of res.checks ?? []) {
      const where = `Check "${String(c.logicalId)}"`;
      names(where, "workQueues", "work queue", [c.queue]);
      names(where, "tools", "tool", [c.tool]);
    }
    for (const u of res.uploadTables ?? []) {
      const where = `Upload table "${String(u.logicalId)}"`;
      names(where, "tables", "table", [u.table]);
      names(where, "workQueues", "work queue", [u.queue]);
      names(where, "tools", "tool", [u.tool]);
    }
    onePerTable(res.uploadTables ?? [], "upload tables");
    for (const u of res.uploadTables ?? []) {
      if (!u.uploadKeys) continue;
      const where = `Upload table "${String(u.logicalId)}": uploadKeys`;
      for (const field of ["managedBy", "actsAs"]) {
        if (kindOf.get(String(u.uploadKeys[field])) !== "roles") error("BAD_REFERENCE", `${where} ${field} names "${String(u.uploadKeys[field])}", which isn't a project role.`);
      }
    }
    for (const n of res.notifyTargets ?? []) names(`Notify target "${String(n.logicalId)}"`, "tools", "tool", [...n.senderTools ?? [], ...n.adminTools ?? []]);
    for (const c of res.content ?? []) {
      const where = `Content "${String(c.logicalId)}"`;
      const table = String(c.table);
      if (kindOf.get(table) !== "tables") {
        error("BAD_REFERENCE", `${where}: "${table}" is not a project table.`);
        continue;
      }
      const types = new Map((columnsOf.get(table) ?? []).map((col) => [String(col.columnName ?? col.name), String(col.columnType ?? col.type)]));
      if (types.get(String(c.key)) !== "SHORT_TEXT") error("BAD_CONTENT", `${where}: key "${String(c.key)}" must be a SHORT_TEXT column of "${table}".`);
      const laterOk = c.whenAddedLater === void 0 || c.whenAddedLater !== null && typeof c.whenAddedLater === "object" && !Array.isArray(c.whenAddedLater);
      const laterKeys = laterOk ? Object.keys(c.whenAddedLater ?? {}) : [];
      const shipped = new Set((c.rows ?? []).flatMap((row) => Object.keys(row)));
      const used = /* @__PURE__ */ new Set([...Object.keys(c.columns ?? {}), ...shipped, ...laterKeys]);
      for (const name of used) if (!types.has(name)) error("BAD_COLUMN", `${where}: column "${name}" is not on table "${table}".`);
      const masked = new Set((columnsOf.get(table) ?? []).filter((col) => col.masked === true).map((col) => String(col.columnName ?? col.name)));
      for (const name of [...shipped, ...laterKeys]) {
        if (masked.has(name)) error("BAD_CONTENT", `${where}: "${name}" is masked, and shipped content isn't secret.`);
      }
      if (!laterOk) error("BAD_CONTENT", `${where}: whenAddedLater is an object, column to value.`);
      for (const name of laterKeys) {
        const policy = String(c.columns?.[name] ?? c.policy ?? "OFFER");
        if (name === String(c.key)) error("BAD_CONTENT", `${where}: whenAddedLater can't set the key column "${name}"; it never changes.`);
        else if (shipped.has(name) && policy !== "ADD") error("BAD_CONTENT", `${where}: whenAddedLater sets "${name}", whose policy is ${policy}. A column the rows also have takes policy ADD.`);
      }
      const keys = (c.rows ?? []).map((row) => String(row[c.key] ?? "").trim());
      if (keys.includes("")) error("BAD_CONTENT", `${where}: every row needs "${String(c.key)}".`);
      const twice = keys.find((k, i) => k && keys.indexOf(k) !== i);
      if (twice !== void 0) error("BAD_CONTENT", `${where} has two rows with ${String(c.key)} "${twice}".`);
    }
    for (const name of secretNames) {
      if (input.localSecrets === null) warn("NO_LOCAL_SECRET", `SecretRef "${name}": there is no .env.test, so nothing checks its value here. The deploy needs it in the tenant.`);
      else if (!input.localSecrets.includes(name)) error("MISSING_SECRET", `SecretRef "${name}" has no value in .env.test.`);
    }
    const declared = m.variables ?? {};
    if (input.variables) {
      for (const name of Object.keys(declared)) {
        const v = declared[name];
        if (v.required && !(name in input.variables) && (v.defaultValue === void 0 || v.defaultValue === null)) error("MISSING_VARIABLE", `Variable "${name}" is required, and the stage doesn't set it.`);
      }
    }
    const text = JSON.stringify({ resources: res, apps: m.apps, permissions: m.permissions });
    for (const v of new Set(matchAll(VARIABLE, text).map((x) => x[1]))) {
      if (!(v in declared) && !/^(user|principal)\./.test(v)) warn("UNDECLARED_VARIABLE", `{{${v}}} is used, but no variable by that name is declared, so it stays as text.`);
    }
    const p = m.permissions ?? {};
    const tableOk = (where, table, rules) => {
      if (kindOf.get(table) !== "tables") {
        error("UNDECLARED_TABLE", `${where}: "${table}" is not a project table.`);
        return;
      }
      const names2 = new Set((columnsOf.get(table) ?? []).map((c) => String(c.columnName ?? c.name)));
      for (const r of rules ?? []) if (!names2.has(String(r.columnName))) error("BAD_COLUMN", `${where}: column "${String(r.columnName)}" is not on table "${table}".`);
    };
    const predicateOk = (where, v) => {
      try {
        normalizePredicate(v, where);
      } catch (e) {
        error("BAD_PREDICATE", e.message);
      }
    };
    const roles = new Set((p.roles ?? []).map((r) => String(r.logicalId)));
    for (const t of p.roleOnlyTables ?? []) names("roleOnlyTables", "tables", "table", [t]);
    for (const r of p.roles ?? []) {
      if (r.members) {
        const where = `Role "${String(r.logicalId)}": members`;
        names(where, "tables", "table", [r.members.table]);
        hasColumns(where, String(r.members.table), [r.members.emailColumn, ...(r.members.where ?? []).map((c) => c.column)].map(String));
        if (!(r.members.where ?? []).length) error("BAD_ROLE", `${where} need a where, such as the column that names the role.`);
        if (!(p.roleOnlyTables ?? []).includes(r.members.table)) error("BAD_ROLE", `${where} come from "${String(r.members.table)}", so make it roleOnly. Otherwise anyone who can write to it could give themselves the role.`);
      }
      for (const tp of r.tablePolicies ?? []) {
        tableOk(`Role "${String(r.logicalId)}"`, String(tp.table), tp.columnRules);
        predicateOk(`Role "${String(r.logicalId)}"`, tp.rowPredicate);
      }
    }
    const teamNames = /* @__PURE__ */ new Map();
    for (const t of p.teams ?? []) {
      const id = String(t.logicalId);
      const name = typeof t.name === "string" ? t.name.trim() : "";
      if (!name) error("BAD_TEAM", `Team "${id}" needs a name.`);
      else if (teamNames.has(name.toLowerCase())) error("BAD_TEAM", `Teams "${teamNames.get(name.toLowerCase())}" and "${id}" are both named "${name}". Roles and grants name a team by its name, so each needs its own.`);
      else teamNames.set(name.toLowerCase(), id);
      if (t.managedBy !== void 0 && kindOf.get(String(t.managedBy)) !== "teams") error("BAD_REFERENCE", `Team "${id}": managedBy names "${String(t.managedBy)}", which isn't a project team.`);
      for (const e of Array.isArray(t.leads) ? t.leads : []) {
        if (typeof e !== "string" || !/^[^@\s]+@[^@\s]+$/.test(e.trim())) error("BAD_TEAM", `Team "${id}": leads lists "${String(e)}", which isn't an email address.`);
      }
      if (t.directory !== void 0) {
        const sides = ["members", "leads"].filter((side) => t.directory?.[side] !== void 0);
        const values = (side) => ["departments", "titles"].flatMap((f) => Array.isArray(t.directory?.[side]?.[f]) ? t.directory[side][f] : []);
        if (!sides.length) error("BAD_TEAM", `Team "${id}": a directory rule needs at least one department or title, for members or for leads.`);
        for (const side of sides) if (!values(side).some((v) => typeof v === "string" && v.trim())) error("BAD_TEAM", `Team "${id}": directory ${side} names no department or title.`);
      }
      if (!(Array.isArray(t.leads) && t.leads.length) && t.managedBy === void 0 && t.directory?.leads === void 0) {
        error("BAD_TEAM", `Team "${id}" would have nobody to run it: give it leads (company members' emails), a managedBy team, or a directory rule with a leads side.`);
      }
    }
    for (const rls of p.rowLevelSecurity ?? []) {
      if (!roles.has(String(rls.role))) error("BAD_REFERENCE", `rowLevelSecurity names role "${String(rls.role)}", which is not in permissions.roles.`);
      tableOk(`Row security on "${String(rls.table)}"`, String(rls.table), rls.columnRules);
      predicateOk(`Row security on "${String(rls.table)}"`, rls.rowPredicate);
    }
    for (const g of p.grants ?? []) {
      const kind = kindOf.get(String(g.resource));
      if (!kind || kind === "roles" || kind === "teams") error("BAD_REFERENCE", `A grant names "${String(g.resource)}", which is not a project resource.`);
      else if (["content", "upgradeSteps", "liveCounts", "changeLogs", "bucketFeeds", "checks", "uploadTables", "notifyTargets", "metrics", "alarms", "archives", "externalAgents", "companyFirewallSettings"].includes(kind)) error("BAD_GRANT", `A grant names "${String(g.resource)}" (${kind}), which has no sharing. Grants can name types, secretRefs, appKeys, phoneNumbers and workQueues among the project's other resources.`);
      const level = String(g.level).toUpperCase();
      if (!LEVELS.includes(level)) error("BAD_GRANT", `Unknown level "${String(g.level)}": use VIEW, USE, EDIT or ADMIN, or REVEAL on a secretRef.`);
      else if (kind === "secretRefs" && !["VIEW", "READ", "USE", "WRITE", "REVEAL"].includes(level)) error("BAD_GRANT", `Grant on "${String(g.resource)}": Secrets are shared for use: give USE, or REVEAL on a secret marked revealable. Manage a secret in Autessa.`);
      else if (kind === "appKeys" && !["VIEW", "READ", "USE", "WRITE"].includes(level)) error("BAD_GRANT", `Grant on "${String(g.resource)}": App keys are use-only: give USE. Nobody can view, rotate or widen a key through a grant.`);
      else if (kind !== "secretRefs" && kind !== "appKeys" && level === "REVEAL") error("BAD_GRANT", `Grant on "${String(g.resource)}": REVEAL is only for secretRefs.`);
    }
    for (const k of p.apiKeyScopes ?? []) {
      for (const ref of k.resources ?? []) {
        if (!["tables", "tools", "agents", "managers", "webhooks"].includes(kindOf.get(String(ref)) ?? "")) error("BAD_REFERENCE", `apiKeyScopes "${String(k.keyName)}": "${String(ref)}" is not a project table, tool, agent, manager or webhook.`);
      }
    }
    for (const problem of firewallProblems(m)) error("BAD_FIREWALL", problem);
    for (const a of m.apps ?? []) {
      const id = String(a.logicalId);
      if (!a.name) error("BAD_APP", `App "${id}" needs a name.`);
      if (a.entry && !(a.files ?? []).some((f) => f.path === a.entry)) error("BAD_APP", `App "${id}": entry "${String(a.entry)}" is not one of its files.`);
      const mode = String(a.auth?.mode ?? "");
      if (mode === "AUTH_CODE") error("BAD_APP", `App "${id}": AUTH_CODE would put the code in the project. Use CUSTOM_AUTH or TOKEN.`);
      if (["PUBLIC", "CUSTOM_AUTH", "TOKEN"].includes(mode) && !a.auth?.publicSlug) error("BAD_APP", `App "${id}": auth.publicSlug is required for ${mode}.`);
      if (a.grants !== void 0 && a.grants !== null) {
        const g = a.grants;
        if (mode === "COMPANY_MEMBERS") error("BAD_APP_GRANT", `App "${id}": a COMPANY_MEMBERS app acts as each viewer, so grants don't apply. Remove grants, or use another auth mode.`);
        for (const k of Object.keys(g)) if (!["tools", "agents", "managers", "tables"].includes(k)) error("BAD_APP_GRANT", `App "${id}": grants has no "${k}". It takes tools, agents, managers and tables.`);
        const named = (list, kind, label) => {
          for (const ref of Array.isArray(list) ? list : []) {
            if (kindOf.get(String(ref)) !== kind) error("BAD_APP_GRANT", `App "${id}": grants.${label} names "${String(ref)}", which is not a ${label.slice(0, -1)} in the project.`);
          }
        };
        named(g.tools, "tools", "tools");
        named(g.agents, "agents", "agents");
        named(g.managers, "managers", "managers");
        for (const t of Array.isArray(g.tables) ? g.tables : []) {
          if (kindOf.get(String(t?.table)) !== "tables") error("BAD_APP_GRANT", `App "${id}": grants.tables names "${String(t?.table)}", which is not a table in the project.`);
          const ops = Array.isArray(t?.operations) ? t.operations : [];
          if (!ops.length) error("BAD_APP_GRANT", `App "${id}": grants.tables entry "${String(t?.table)}" needs operations (READ, WRITE or DELETE).`);
          for (const o of ops) if (!["READ", "WRITE", "DELETE"].includes(String(o))) error("BAD_APP_GRANT", `App "${id}": "${String(o)}" is not a table operation. Use READ, WRITE or DELETE.`);
        }
      }
      for (const f of a.files ?? []) {
        const text2 = input.appText?.[String(f.hash)];
        if (text2 !== void 0) checkRefs(`App "${id}", file ${String(f.path)},`, text2);
      }
    }
    return { errors, warnings, counts };
  }
  function formatChecks(r) {
    const lines = [];
    const parts = Object.keys(r.counts).filter((k) => r.counts[k]).map((k) => `${r.counts[k]} ${k}`);
    lines.push(`Would deploy: ${parts.join(", ") || "nothing"}`);
    for (const w of r.warnings) lines.push(`  note   ${w.message}`);
    for (const e of r.errors) lines.push(`  ERROR  [${e.code}] ${e.message}`);
    lines.push("", r.errors.length ? `${r.errors.length} problem${r.errors.length === 1 ? "" : "s"} to fix before deploying.` : "Ready to deploy.");
    return lines.join("\n");
  }

  // src/harness/core/session.ts
  function defaultActors(b) {
    const roles = [...b.roles.keys()].map((r) => ({ id: `role:${r}`, label: String(b.roles.get(r).name ?? r), group: "Roles", as: r }));
    const teams = [...b.teams.keys()].map((t) => ({ id: `team:${t}`, label: String(b.teams.get(t).name ?? t), group: "Teams", as: { teams: [String(b.teams.get(t).name ?? t)] } }));
    return [{ id: "owner", label: "Table owner (sees everything)", as: null }, ...roles, ...teams];
  }
  function applyDevDoc(b, doc) {
    if (doc?.clock !== void 0) b.setClock(doc.clock);
    if (doc?.bank !== void 0) b.setBank(doc.bank);
    for (const t of Object.keys(doc?.seed ?? {})) b.seed(t, doc.seed[t]);
    for (const step2 of doc?.run ?? []) {
      const r = b.run(String(step2.tool), step2.inputs ?? {}, step2.as === void 0 ? {} : { as: step2.as });
      if (!r.ok) throw new Error(`Dev seed: ${String(step2.tool)} failed: ${r.error}`);
    }
    return doc?.actors ?? defaultActors(b);
  }
  var Session = class {
    constructor(input, host) {
      __publicField(this, "host", host);
      __publicField(this, "backend");
      __publicField(this, "results", []);
      __publicField(this, "devStates", /* @__PURE__ */ new Map());
      __publicField(this, "actors", []);
      this.backend = new Backend(input, host);
    }
    /** `method` and a JSON array of arguments. Returns `{result}` or `{error}` as JSON. */
    call(method, argsJson) {
      try {
        const a = JSON.parse(argsJson || "[]");
        const result = this.dispatch(method, a);
        return JSON.stringify({ result: result === void 0 ? null : result });
      } catch (e) {
        return JSON.stringify({ error: e?.message ?? String(e) });
      }
    }
    dispatch(method, a) {
      const b = this.backend;
      switch (method) {
        case "version":
          return HARNESS_VERSION;
        case "seed":
          return b.seed(a[0], a[1]);
        case "rows":
          return b.rows(a[0], a[1] ?? {});
        case "run":
          return b.run(a[0], a[1] ?? {}, a[2] ?? {});
        case "stub":
          return b.stub(a[0]);
        case "clearStubs":
          return b.clearStubs();
        case "calls":
          return b.calls(a[0] ?? void 0);
        case "clearCalls":
          return b.clearCalls();
        case "setClock":
          return b.setClock(a[0]);
        case "advance":
          return b.advance(a[0]);
        case "now":
          return b.isoNow();
        case "snapshot":
          return b.snapshot();
        case "changes":
          return b.changes();
        case "reset":
          return b.reset();
        case "problems":
          return b.problems;
        case "agentInfo":
          return b.agentRunner.info(String(a[0]));
        case "agentStart":
          return b.agentStart(String(a[0]), String(a[1] ?? ""), a[2] ?? {});
        case "agentStep":
          return b.agentStep(String(a[0]), a[1]);
        // One whole turn: {conversationId, reply, blocked, stopReason, error, errorCategory, toolCalls, turns, logs}.
        // Model turns go through the host's modelTurn (the Node runner has one when a key is set).
        case "chat":
          return b.agentRunner.chat(String(a[0]), String(a[1] ?? ""), a[2] ?? {});
        case "runAgent":
          return b.runAgent(String(a[0]), String(a[1] ?? ""), a[2] ?? {});
        case "runCases": {
          const r = runCaseFile(b, a[0], String(a[1]), a[2] ?? void 0);
          this.results.push(r);
          return r;
        }
        case "report":
          return { text: formatReport(this.results), passed: allPassed(this.results) };
        case "check": {
          const r = checkManifest({ ...a[0], parse: (s) => this.host.parseScript(s) });
          return { ...r, text: formatChecks(r) };
        }
        case "devInit": {
          this.actors = applyDevDoc(b, a[0]);
          const seeded = b.store.dump();
          const clock = b.now();
          for (const app of a[1]) {
            const actors = this.actors.filter((x) => !x.apps || x.apps.includes(app));
            this.devStates.set(app, {
              actors,
              actorId: actors[0]?.id ?? "",
              reset: () => {
                b.store.restore(seeded);
                b.setClock(clock);
                b.clearCalls();
              }
            });
          }
          return null;
        }
        case "devHttp":
          return handleHttp(b, this.devStates.get(String(a[0])), a[1], a[2], a[3] ?? "");
        case "devPage":
          return withDevBar(String(a[0]));
        case "devLibrary":
          return { marker: DEV_LIBRARY_MARKER, files: devLibrary(a[0]) };
        default:
          throw new Error(`Unknown local runner method ${method}.`);
      }
    }
  };
  function createSession(inputJson, host) {
    return new Session(JSON.parse(inputJson), host);
  }
  return __toCommonJS(core_exports);
})();
