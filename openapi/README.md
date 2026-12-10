# The Autessa OpenAPI spec

`autessa-openapi.json` is the API description the Java models are generated from (OpenAPI 3.1).

- **Regenerate:** replace this file with the current Autessa API spec and run `./mvnw install`. The build rewrites it as OpenAPI 3.0 in `autessa-core/target/openapi/` (so every `$ref` keeps its class name) and generates `com.autessa.generated.model`.
- **Schema check:** `autessa-cdk` validates built manifests against `manifest-v2.schema.json`, built from `#/components/schemas/ManifestV2` at build time.
- **Never edit generated classes.** Change the spec instead.
