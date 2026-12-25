# autessa-cdk-gradle-plugin

The [Autessa CDK](../autessa-cdk/README.md) for Gradle (plugin id `com.autessa.cdk`): twelve tasks, `autessaInit`, `autessaBuild`, `autessaDiff`, `autessaDeploy`, `autessaRollback`, `autessaRemove`, `autessaDeployments`, `autessaPull`, `autessaPublish`, `autessaTest`, `autessaDev` and `autessaChat`, for Java teams who keep their Autessa setup in a repo.

## Quickstart

**1. Apply the plugin** (`build.gradle.kts`):

```kotlin
plugins {
    java
    id("com.autessa.cdk") version "0.4.0"
}

dependencies {
    implementation("com.autessa:autessa-cdk:0.4.0")
}
```

The plugin comes from the Gradle Plugin Portal and the libraries from Maven Central.

**2. Set the stage's deploy key** (a company admin creates it in Settings → Deploy keys; see [Keys](../README.md#keys)):

```bash
export AUTESSA_DEPLOY_KEY_DEV="<deploy key>"
```

On Windows (PowerShell):

```powershell
$env:AUTESSA_DEPLOY_KEY_DEV = "<deploy key>"
```

**3. See what would change, then deploy:**

```bash
./gradlew autessaDiff -Pautessa.stage=dev
./gradlew autessaDeploy -Pautessa.stage=dev
```

On Windows (PowerShell):

```powershell
.\gradlew autessaDiff "-Pautessa.stage=dev"
.\gradlew autessaDeploy "-Pautessa.stage=dev"
```

Expected output:

```
> Task :autessaDiff
Built 3 resource(s) and 1 file(s) to .autessa/manifest.json
Stage dev (YOUR_DEV_COMPANY_ID): 3 to create, 0 to update, 0 to delete, 0 unchanged
  + table            tickets
...
```

With the `java` plugin applied, the tasks compile your code first and load your project class from it.

## Reference

The full CDK reference is in [docs/cdk-reference.md](../docs/cdk-reference.md).

| Task | Options |
|---|---|
| `autessaBuild` | |
| `autessaDiff` | `-Pautessa.prune`, `-Pautessa.failOnWiden` (fail the task when access widens) |
| `autessaDeploy` | `-Pautessa.prune`, `-Pautessa.wait=false`, `-Pautessa.allowWiden=true` (deploy refuses changes that widen access without it), `-Pautessa.allowPurchase=true` (deploy refuses changes that cost money, marked `WILL PURCHASE`, without it; the stage must also set `allowPhonePurchase: true`), `-Pautessa.adopt=true` (deploy refuses to take over a resource already in the tenant, marked `ADOPT`, without it), `-Pautessa.allowDestructive=true` (deploy refuses to delete columns and their data, marked `DELETES DATA`, without it) |
| `autessaPull` | `-Pautessa.resources=tickets,triage`, `-Pautessa.force` |
| `autessaRollback` | `-Pautessa.to=<deploymentId>` |
| `autessaRemove` | Removes the whole project from `-Pautessa.stage`: previews it, prints each step (`DELETES DATA` on the ones that delete data), then asks you to type the project's name. `-Pautessa.confirm=<project name>` (for pipelines, no prompt), `-Pautessa.revokeDeployKeys=true` (also revoke the company's deploy keys that deploy only this project), `-Pautessa.wait=false` |
| `autessaDeployments` | `-Pautessa.limit=20` |
| `autessaPublish` | Publishes what the stage has deployed to the Marketplace, as the listing in `autessa.listing.yaml` (created the first time, then a new version each time). One stage, not a fanout group; the stage's deploy key needs "Publish to Marketplace". `-Pautessa.listingVersion=1.2.0` (default 1.0.0, then the next patch), `-Pautessa.changelog=<text>`, `-Pautessa.release=draft` (default), `company` or `review`, `-Pautessa.notes=<text>` (for the reviewers) |
| `autessaTest` | `-Pautessa.beforeDeploy` (the offline deploy checks), `-Pautessa.only=<name>` |
| `autessaDev` | `-Pautessa.port=5400` |
| `autessaChat` | `-Pautessa.agent=<logicalId>`, `-Pautessa.models=autessa` (default) or `stub`, `-Pautessa.asUser=<email>`; with `-Pautessa.stage=<name>`, chats with it in that stage's tenant, with the stage's deploy key; run with `--console=plain` |
| `autessaInit` | `-Pautessa.template=agent`, `-Pautessa.name=<name>`, `-Pautessa.dir=<folder>` (default `./<name>`); writes a Gradle project and refuses to overwrite files |

### Refusals

| Exit code (CLIs) | Meaning | This goal fails with |
|---|---|---|
| 0 | OK | success |
| 1 | Error: a request failed, or a deployment ended FAILED | the error |
| 2 | Usage: bad flags, arguments or project files | the problem, in plain words |
| 3 | Refused: a change widens access | `Refused: a change widens access. ... rerun with -Pautessa.allowWiden=true.` |
| 4 | Refused: a change costs money (WILL PURCHASE) | `Refused: a change costs money (WILL PURCHASE). ... rerun with -Pautessa.allowPurchase=true.` |
| 5 | Refused: a change takes over an existing resource (ADOPT) | `Refused: a change takes over an existing resource (ADOPT). ... rerun with -Pautessa.adopt=true.` |
| 6 | Refused: a change deletes data (DELETES DATA) | `Refused: a change deletes data (DELETES DATA). ... rerun with -Pautessa.allowDestructive=true.` |
| 7 | Refused: the offline checks found a problem | `Refused: the offline checks found problems. ... Fix them, or rerun with -Pautessa.skipChecks=true.` |

When several refusals apply, the lowest code wins. In Java code, `AutessaCommands` throws `DeployRefusedException`, and `exitCode()` gives the code.

```kotlin
autessa {
    projectClass.set("com.example.SupportDesk")   // optional: META-INF/services or autessa.yaml also work
    stage.set("dev")                              // optional default; -Pautessa.stage wins
    stagesFile.set(file("autessa.stages.yaml"))
    baseUrl.set("https://api.autessa.com")
}
```

## Building this plugin

This is a separate Gradle build that uses `autessa-cdk` from the Maven build, and takes its version from the root `pom.xml`:

```bash
cd ..
./mvnw install
cd gradle-plugin
./gradlew build
```

## Running in CI (GitHub Actions and others)

The tasks need nothing but Java and the stage's deploy key in the environment variable that `autessa.stages.yaml` names (`deployKeyEnv`). Stage variables and `permissions: { drift: report | reset }` come from the stages file and are sent with the preview and the deploy.

```yaml
# .github/workflows/deploy.yml (in your project)
on:
  pull_request:
  push:
    branches: [main]
jobs:
  preview:
    if: github.event_name == 'pull_request'
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with: { distribution: temurin, java-version: '21' }
      - name: Preview (fails if access widens)
        run: ./gradlew autessaDiff -Pautessa.stage=dev -Pautessa.failOnWiden=true
        env:
          AUTESSA_DEPLOY_KEY_DEV: ${{ secrets.AUTESSA_PREVIEW_KEY_DEV }}   # "Preview changes" only
  deploy:
    if: github.event_name == 'push'
    runs-on: ubuntu-latest
    environment: dev                 # the deploy key is an environment secret
    concurrency: autessa-dev         # one deploy to a stage at a time
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with: { distribution: temurin, java-version: '21' }
      - name: Deploy
        run: ./gradlew autessaDeploy -Pautessa.stage=dev
        env:
          AUTESSA_DEPLOY_KEY_DEV: ${{ secrets.AUTESSA_DEPLOY_KEY_DEV }}    # "Preview changes" and "Deploy"
```

Pull requests get a key that can only preview, so code from a pull request can never deploy. The key that can deploy is only in the `dev` environment, which you can protect with required reviewers.

A failure (bad project, missing key, widened access with `failOnWiden`, or on deploy without `allowWiden`; a `WILL PURCHASE` change on deploy without `allowPurchase`; a failed deployment) fails the task, so the CI step fails with it.
