# autessa-cdk

The Autessa CDK for Java: infrastructure as code for Autessa, with a Maven plugin and a Gradle plugin (`com.autessa.cdk`). Part of the official [Autessa Java SDK](https://github.com/Autessa-Inc/autessa-java). The same CDK is available for Python and TypeScript (see below).

Stop clicking the same tenant together by hand in every environment. The Autessa CDK is for Java teams who want their Autessa tables, AutessaScript tools, agents, React apps, phone numbers and permissions in a repo: define them in Java (or YAML), test them on your machine, preview every change, then deploy to one tenant or many.

## Before you start

- Java 17 or later, and Maven 3.6.3+ or Gradle 8. Node is only needed if your project has React apps for `dev` to build.
- A deploy key for the tenant. A company admin creates it in Autessa under Settings → Deploy keys: "Preview changes" lets it run `diff`, "Deploy" lets it run `deploy`, and "Publish to Marketplace" lets it run `publish`. See [Keys](../README.md#keys).

## Quickstart

**1. Create a project:**

```bash
mvn com.autessa:autessa-cdk-maven-plugin:0.5.0:init -Dautessa.template=agent -Dautessa.name=order-helper
cd order-helper
```

On Windows (PowerShell):

```powershell
mvn com.autessa:autessa-cdk-maven-plugin:0.5.0:init "-Dautessa.template=agent" "-Dautessa.name=order-helper"
cd order-helper
```

This writes a Maven project with the `autessa-cdk` dependency and the `autessa-cdk-maven-plugin`, one agent, with its firewall config, one tool (`tools/lookup.as`), a test file and `autessa.stages.yaml`. The agent is a few lines of Java:

```java
p.agent("OrderHelper")
    .instructions("You help customers check on their orders.")
    .model("small")
    .tools(lookup)
    .firewall(Map.of("userInputs", Map.of("promptInjection", "BLOCK")));
```

**2. Test it on your machine** (no account, the model is stubbed):

```bash
mvn autessa-cdk:test
```

**3. Set your deploy key** and put your company's id in `autessa.stages.yaml`:

```bash
export AUTESSA_DEPLOY_KEY_DEV="<deploy key>"
```

On Windows (PowerShell):

```powershell
$env:AUTESSA_DEPLOY_KEY_DEV = "<deploy key>"
```

**4. Preview, then deploy:**

```bash
mvn autessa-cdk:diff -Dautessa.stage=dev
mvn autessa-cdk:deploy -Dautessa.stage=dev
```

On Windows (PowerShell):

```powershell
mvn autessa-cdk:diff "-Dautessa.stage=dev"
mvn autessa-cdk:deploy "-Dautessa.stage=dev"
```

`diff` lists what a deploy would create, change or delete (here the tool and the agent) and marks every change that gives anyone more access `WIDENS`. In CI, add `-Dautessa.failOnWiden=true` to fail the build on those.

Using Gradle? `gradle autessaInit -Pautessa.template=agent -Pautessa.name=order-helper`, then `gradle autessaTest`, `autessaDiff` and `autessaDeploy` with `-Pautessa.stage=dev`. See the [Gradle plugin](../gradle-plugin/README.md).

## Commands

`init`, `build`, `diff`, `deploy`, `rollback`, `remove`, `deployments`, `pull`, `publish`, `test`, `dev` and `chat`, the same in Maven (`mvn autessa-cdk:<command>`), Gradle (`gradle autessa<Command>`) and Java (`AutessaCommands`). `chat` talks to an agent with its tools running on your machine; it needs a developer key made by a company admin (the free key from [Get a free API key](https://builder.autessa.com/get-api-key), if you signed up yourself) or an API key with the "Run agents locally" permission, or `-Dautessa.models=stub` for stubbed replies.

## Learn more

- [CDK reference](../docs/cdk-reference.md): every construct, [the firewall](../docs/cdk-reference.md#the-firewall), test files, the local runner, stages, diff output and refusals.
- [Maven plugin](../autessa-cdk-maven-plugin/README.md) and [Gradle plugin](../gradle-plugin/README.md): options and CI.
- A complete project: [examples/cdk-project](../examples/cdk-project).

## The Autessa CDK in every language

| Language | Install | Preview, then deploy |
|---|---|---|
| Python | `pip install autessa-cdk` | `autessa-cdk diff --stage dev`, then `autessa-cdk deploy --stage dev` |
| TypeScript | `npm install @autessa/cdk` | `npx autessa-cdk diff --stage dev`, then `npx autessa-cdk deploy --stage dev` |
| Java (Maven) | `com.autessa:autessa-cdk` and the plugin `com.autessa:autessa-cdk-maven-plugin` | `mvn autessa-cdk:diff -Dautessa.stage=dev`, then `mvn autessa-cdk:deploy -Dautessa.stage=dev` |
| Java (Gradle) | `id("com.autessa.cdk") version "0.5.0"` and `com.autessa:autessa-cdk` | `gradle autessaDiff -Pautessa.stage=dev`, then `gradle autessaDeploy -Pautessa.stage=dev` |

Docs per language: [Python](https://github.com/Autessa-Inc/autessa-python/tree/main/packages/autessa-cdk), [TypeScript](https://github.com/Autessa-Inc/autessa-js/tree/main/packages/cdk), [Java](https://github.com/Autessa-Inc/autessa-java/tree/main/autessa-cdk). A complete project to start from: [autessa-cdk-sample](https://github.com/Autessa-Inc/autessa-cdk-sample). In CI: [autessa-deploy-action](https://github.com/Autessa-Inc/autessa-deploy-action) for TypeScript and Java projects; for Python, run the two commands above in your workflow.
