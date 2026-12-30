# Example: a support desk built with the Autessa CDK

A tickets table, a triage tool, an agent with its firewall config, a phone number, and who may use what, in [SupportDesk.java](src/main/java/com/example/desk/SupportDesk.java).

```bash
cd ../.. && ./mvnw install -DskipTests && cd examples/cdk-project
../../mvnw autessa-cdk:build                     # writes .autessa/manifest.json; no key needed
export AUTESSA_DEPLOY_KEY_DEV=...                # then edit autessa.stages.yaml with your company id
../../mvnw autessa-cdk:diff -Dautessa.stage=dev
../../mvnw autessa-cdk:deploy -Dautessa.stage=dev
```

On Windows (PowerShell):

```powershell
cd ..\..
.\mvnw install -DskipTests
cd examples\cdk-project
..\..\mvnw autessa-cdk:build                      # writes .autessa\manifest.json; no key needed
$env:AUTESSA_DEPLOY_KEY_DEV = "<deploy key>"       # then edit autessa.stages.yaml with your company id
..\..\mvnw autessa-cdk:diff "-Dautessa.stage=dev"
..\..\mvnw autessa-cdk:deploy "-Dautessa.stage=dev"
```

See [autessa-cdk](../../autessa-cdk/README.md).
