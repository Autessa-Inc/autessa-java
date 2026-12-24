# autessa-cdk-maven-plugin

The [Autessa CDK](../autessa-cdk/README.md) for Maven: twelve goals, `mvn autessa-cdk:init`, `build`, `diff`, `deploy`, `rollback`, `remove`, `deployments`, `pull`, `publish`, `test`, `dev` and `chat`, for Java teams who keep their Autessa setup in a repo.

## Quickstart

**1. Add the plugin** (and `autessa-cdk` as a dependency, for your project class):

```xml
<build>
  <plugins>
    <plugin>
      <groupId>com.autessa</groupId>
      <artifactId>autessa-cdk-maven-plugin</artifactId>
      <version>0.3.0</version>
    </plugin>
  </plugins>
</build>
```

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
mvn autessa-cdk:diff -Dautessa.stage=dev
mvn autessa-cdk:deploy -Dautessa.stage=dev
```

On Windows (PowerShell):

```powershell
mvn autessa-cdk:diff "-Dautessa.stage=dev"
mvn autessa-cdk:deploy "-Dautessa.stage=dev"
```

Expected output:

```
[INFO] Built 3 resource(s) and 1 file(s) to .autessa/manifest.json
[INFO] Stage dev (YOUR_DEV_COMPANY_ID): 3 to create, 0 to update, 0 to delete, 0 unchanged
[INFO]   + table            tickets
...
[INFO] Deployment dep_123 on dev (YOUR_DEV_COMPANY_ID) SUCCEEDED
```

Each goal compiles your project first, so your project class is always current.

## Reference

The full CDK reference is in [docs/cdk-reference.md](../docs/cdk-reference.md).

| Goal | Options |
|---|---|
| `autessa-cdk:build` | |
| `autessa-cdk:diff` | `-Dautessa.prune`, `-Dautessa.failOnWiden` (fail the build when access widens) |
| `autessa-cdk:deploy` | `-Dautessa.prune`, `-Dautessa.wait=false` (start and return), `-Dautessa.allowWiden=true` (deploy runs a preview first and refuses any change that widens access unless this is set), `-Dautessa.allowPurchase=true` (deploy refuses changes that cost money, marked `WILL PURCHASE`, unless this is set; the stage must also set `allowPhonePurchase: true`), `-Dautessa.adopt=true` (deploy refuses to take over a resource already in the tenant, marked `ADOPT`, unless this is set), `-Dautessa.allowDestructive=true` (deploy refuses to delete columns and their data, marked `DELETES DATA`, unless this is set) |
| `autessa-cdk:pull` | `-Dautessa.resources=tickets,triage`, `-Dautessa.force` |
| `autessa-cdk:rollback` | `-Dautessa.to=<deploymentId>` |
| `autessa-cdk:remove` | Removes the whole project from `-Dautessa.stage`: previews it, prints each step (`DELETES DATA` on the ones that delete data), then asks you to type the project's name. `-Dautessa.confirm=<project name>` (for pipelines, no prompt), `-Dautessa.revokeDeployKeys=true` (also revoke the company's deploy keys that deploy only this project), `-Dautessa.wait=false` |
| `autessa-cdk:deployments` | `-Dautessa.limit=20` |
| `autessa-cdk:publish` | Publishes what the stage has deployed to the Marketplace, as the listing in `autessa.listing.yaml` (created the first time, then a new version each time). One stage, not a fanout group; the stage's deploy key needs "Publish to Marketplace". `-Dautessa.listingVersion=1.2.0` (default 1.0.0, then the next patch; one the listing already has changes nothing), `-Dautessa.changelog=<text>`, `-Dautessa.release=draft` (default, private to your company's listing editors), `company` (shown to your company) or `review` (submitted; public listings wait for Autessa's review), `-Dautessa.notes=<text>` (notes for the reviewers) |
| `autessa-cdk:test` | `-Dautessa.beforeDeploy=true` (the offline deploy checks), `-Dautessa.only=<name>`, `-Dautessa.maxTools=N` |
| `autessa-cdk:dev` | `-Dautessa.port=5400`, `-Dautessa.apps=a,b`, `-Dautessa.skipBuild` |
| `autessa-cdk:chat` | `-Dautessa.agent=<logicalId>` (required), `-Dautessa.models=autessa` (default: Autessa answers as it would the deployed agent; the tools run here) or `stub` (stubbed replies, no key), `-Dautessa.asUser=<email>` (the app user the agent sees). With `-Dautessa.stage=<name>`, chats with it in that stage's tenant instead, with the stage's deploy key (it needs the "Chat with agents from your machine" permission) |
| `autessa-cdk:init` | `-Dautessa.template=agent`, `-Dautessa.name=<name>` (required), `-Dautessa.dir=<folder>` (default `./<name>`). Needs no project; refuses to overwrite files. Before the plugin group is known to Maven, run it as `mvn com.autessa:autessa-cdk-maven-plugin:0.3.0:init ...` |

### Refusals

| Exit code (CLIs) | Meaning | This goal fails with |
|---|---|---|
| 0 | OK | success |
| 1 | Error: a request failed, or a deployment ended FAILED | the error |
| 2 | Usage: bad flags, arguments or project files | the problem, in plain words |
| 3 | Refused: a change widens access | `Refused: a change widens access. ... rerun with -Dautessa.allowWiden=true.` |
| 4 | Refused: a change costs money (WILL PURCHASE) | `Refused: a change costs money (WILL PURCHASE). ... rerun with -Dautessa.allowPurchase=true.` |
| 5 | Refused: a change takes over an existing resource (ADOPT) | `Refused: a change takes over an existing resource (ADOPT). ... rerun with -Dautessa.adopt=true.` |
| 6 | Refused: a change deletes data (DELETES DATA) | `Refused: a change deletes data (DELETES DATA). ... rerun with -Dautessa.allowDestructive=true.` |
| 7 | Refused: the offline checks found a problem | `Refused: the offline checks found problems. ... Fix them, or rerun with -Dautessa.skipChecks=true.` |

When several refusals apply, the lowest code wins. In Java code, `AutessaCommands` throws `DeployRefusedException`, and `exitCode()` gives the code.

Every goal also takes:

| Option | Default |
|---|---|
| `-Dautessa.stage` | (required except for build, test, dev, chat and init) a stage or fanout name from `autessa.stages.yaml` |
| `-Dautessa.projectClass` | found through `META-INF/services/com.autessa.cdk.AutessaProject`, else `autessa.yaml` |
| `-Dautessa.projectDir` | `${project.basedir}` |
| `-Dautessa.stagesFile` | `autessa.stages.yaml` |
| `-Dautessa.baseUrl` | env `AUTESSA_BASE_URL`, else `https://api.autessa.com` |
| `-Dautessa.skip` | `false` |

You can also set them in the plugin's `<configuration>`. A failure (bad project, missing key, failed deployment) fails the build with a plain message.

## Running in CI (GitHub Actions and others)

The goals need nothing but Java, Maven and the stage's deploy key in the environment variable that `autessa.stages.yaml` names (`deployKeyEnv`). Stage variables and `permissions: { drift: report | reset }` come from the stages file and are sent with the preview and the deploy.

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
        with: { distribution: temurin, java-version: '21', cache: maven }
      - name: Preview (fails if access widens)
        run: ./mvnw -B autessa-cdk:diff -Dautessa.stage=dev -Dautessa.failOnWiden=true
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
        with: { distribution: temurin, java-version: '21', cache: maven }
      - name: Deploy
        run: ./mvnw -B autessa-cdk:deploy -Dautessa.stage=dev
        env:
          AUTESSA_DEPLOY_KEY_DEV: ${{ secrets.AUTESSA_DEPLOY_KEY_DEV }}    # "Preview changes" and "Deploy"
```

Pull requests get a key that can only preview, so code from a pull request can never deploy. The key that can deploy is only in the `dev` environment, which you can protect with required reviewers.

`autessa-cdk:` resolves because the plugin is declared in your `pom.xml`. Without that declaration, use the full coordinates: `mvn com.autessa:autessa-cdk-maven-plugin:0.3.0:deploy -Dautessa.stage=dev`. The build fails (non-zero exit) on a bad project, a missing key, widened access with `failOnWiden`, or a failed deployment, so the CI step fails with it.
