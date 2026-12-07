// Generated from the admin API's @Serializable classes by ./gradlew :admin:basekt-admin-api:generateTypeScript.
// Do not edit: CI fails if this file doesn't match the classes.
//
// The contract is additive only within a version: properties and enum values may be added, and clients
// must ignore ones they don't know. Removing, renaming or retyping anything needs a new version.

/** The AdminSchema contract version these types describe. */
export const ADMIN_SCHEMA_VERSION = 1;

/** Any JSON value. */
export type JsonValue = string | number | boolean | null | JsonValue[] | { [key: string]: JsonValue };

/** A JSON object, such as a record keyed by field name. */
export type JsonObject = { [key: string]: JsonValue };

export interface AdminSchema {
  version: number;
  caller: AdminCaller | null;
  resources: AdminResource[];
}

export interface AdminCaller {
  id: string;
  roles: string[];
}

export interface AdminResource {
  name: string;
  fields: AdminField[];
  relations: AdminRelation[];
  operations: Operation[];
  searchable: string[];
  sortable: string[];
  actions: AdminAction[];
  group: string | null;
  reports: AdminReport[];
  links: AdminLink[];
  id: AdminId;
  readOnly: boolean;
  filters: AdminFilter[] | null;
  view: AdminView | null;
  deletedField: string | null;
}

export interface AdminField {
  name: string;
  type: FieldType;
  required: boolean;
  values: string[] | null;
  target: string | null;
  rules: Rule[];
  bucket: string | null;
  scopedValues: string[] | null;
  auto: Auto | null;
  list: boolean;
  markdown: MarkdownOptions | null;
  fields: AdminField[] | null;
  itemIds: boolean;
}

export type FieldType = "string" | "int" | "long" | "decimal" | "bool" | "instant" | "enum" | "reference" | "file" | "object";

export type Rule = RuleCustom | RuleLength | RuleMax | RuleMin | RulePattern;

export interface RuleCustom {
  kind: "custom";
  name: string;
}

export interface RuleLength {
  kind: "length";
  min: number | null;
  max: number | null;
}

export interface RuleMax {
  kind: "max";
  value: string;
}

export interface RuleMin {
  kind: "min";
  value: string;
}

export interface RulePattern {
  kind: "pattern";
  regex: string;
  message: string | null;
}

export type Auto = AutoCreatedAt | AutoCreatedBy | AutoDeletedAt | AutoInherited | AutoSequence | AutoState | AutoUpdatedAt | AutoUpdatedBy | AutoVersion;

export interface AutoCreatedAt {
  kind: "createdAt";
}

export interface AutoCreatedBy {
  kind: "createdBy";
}

export interface AutoDeletedAt {
  kind: "deletedAt";
}

export interface AutoInherited {
  kind: "inherited";
  via: string;
  field: string;
}

export interface AutoSequence {
  kind: "sequence";
  prefix: string;
  digits: number;
  start: number;
}

export interface AutoState {
  kind: "state";
}

export interface AutoUpdatedAt {
  kind: "updatedAt";
}

export interface AutoUpdatedBy {
  kind: "updatedBy";
}

export interface AutoVersion {
  kind: "version";
}

export interface MarkdownOptions {
  math: boolean;
  images: boolean;
  maxLength: number;
  imageBucket: string | null;
}

export interface AdminRelation {
  name: string;
  kind: RelationKind;
  target: string;
  field: string;
}

export type RelationKind = "belongsTo" | "hasMany";

export type Operation = "read" | "create" | "update" | "delete";

export interface AdminAction {
  name: string;
  target: ActionTarget;
  input: AdminField[];
  confirm: string | null;
  stateField: string | null;
  from: string[] | null;
}

export type ActionTarget = "record" | "resource";

export interface AdminReport {
  name: string;
  chart: Chart;
  groupBy: string | null;
  function: ReportFunction;
  field: string | null;
  measure: string;
  order: ReportOrder;
  limit: number;
  bucket: TimeBucket | null;
  timeZone: string | null;
  filters: ReportFilter[];
  range: ReportRange | null;
  compare: ReportCompare | null;
}

export type Chart = "number" | "bar" | "line" | "pie";

export type ReportFunction = "count" | "sum" | "avg" | "min" | "max";

export type ReportOrder = "valueDesc" | "valueAsc" | "group";

export type TimeBucket = "day" | "week" | "month" | "year";

export interface ReportFilter {
  field: string;
  operator: ReportOperator;
  values: string[];
}

export type ReportOperator = "eq" | "ne" | "gt" | "gte" | "lt" | "lte" | "in" | "contains" | "null";

export interface ReportRange {
  field: string;
  last: number;
  unit: TimeBucket;
}

export type ReportCompare = "previousPeriod" | "previousYear";

export interface AdminLink {
  label: string;
  url: string;
}

export interface AdminId {
  source: IdSource;
  rules: Rule[];
  key: string[];
  format: IdFormat | null;
}

export type IdSource = "generated" | "natural" | "key";

export type IdFormat = "objectId" | "uuid";

export interface AdminFilter {
  field: string;
  operators: FilterOperator[];
}

export type FilterOperator = "eq" | "ne" | "gt" | "gte" | "lt" | "lte" | "in" | "contains" | "null" | "has";

export interface AdminView {
  cards: AdminCardView | null;
  detailLayout: DetailLayout;
  orderField: string | null;
  label: string | null;
  aside: string[];
  folded: string[];
  listStyles: Record<string, ListStyle>;
  icon: string | null;
}

export interface AdminCardView {
  media: string | null;
  title: string | null;
  subtitle: string | null;
  badge: string | null;
}

export type DetailLayout = "page" | "split" | "sheet";

export type ListStyle = "cards" | "rows" | "tabs";

export interface AdminPage {
  items: JsonObject[];
  nextCursor: string | null;
  hasNext: boolean;
  total: number | null;
  labels: Record<string, Record<string, string>>;
}

export interface AdminAggregatePage {
  groups: AdminAggregateGroup[];
  hasMore: boolean;
}

export interface AdminAggregateGroup {
  key: JsonObject;
  values: JsonObject;
}

export interface AdminLabels {
  labels: Record<string, string>;
}

export interface BulkDeleteRequest {
  ids: string[];
  permanent: boolean;
}

export interface BulkDeleteResult {
  deleted: string[];
  failed: BulkFailure[];
}

export interface BulkFailure {
  id: string;
  error: ApiError;
}

export interface ApiError {
  error: ErrorCode;
  message: string;
  fields: FieldError[];
  requestId: string | null;
}

export type ErrorCode = "bad_request" | "invalid_query" | "unauthorized" | "forbidden" | "not_found" | "read_only" | "conflict" | "payload_too_large" | "unsupported_type" | "validation_failed" | "rejected" | "not_implemented" | "internal_error" | "unavailable";

export interface FieldError {
  field: string;
  code: FieldErrorCode;
  message: string;
}

export type FieldErrorCode = "required" | "type" | "min" | "max" | "length" | "pattern" | "enum" | "custom" | "unknown_field" | "read_only" | "missing_reference" | "rejected" | "unique";

export interface BulkRestoreRequest {
  ids: string[];
}

export interface BulkRestoreResult {
  restored: string[];
  failed: BulkFailure[];
}
