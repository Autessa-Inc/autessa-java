# autessa-cdk

Stop clicking the same tenant together by hand in every environment. The Autessa CDK is for Java teams who want their Autessa tables, AutessaScript tools, agents, React apps, phone numbers and permissions in a repo: define them in Java (or YAML), test them on your machine, preview every change, then deploy to one tenant or many.

> Early release (0.x): APIs may change before 1.0.

## Before you start

- Java 17 or later, and Maven 3.6.3+ or Gradle 8. Node is only needed if your project has React apps for `dev` to build.
- A deploy key for the tenant. A company admin creates it in Autessa under Settings → Deploy keys: "Preview changes" lets it run `diff`, and "Deploy" lets it run `deploy`. See [Keys](../README.md#keys).

## Quickstart

**1. Create a project** (until release, [install from source](../README.md#install-before-release) first):

```bash
mvn com.autessa:autessa-cdk-maven-plugin:0.1.0-SNAPSHOT:init -Dautessa.template=agent -Dautessa.name=order-helper
cd order-helper
```

On Windows (PowerShell):

```powershell
mvn com.autessa:autessa-cdk-maven-plugin:0.1.0-SNAPSHOT:init "-Dautessa.template=agent" "-Dautessa.name=order-helper"
cd order-helper
```

This writes a Maven project with the `autessa-cdk` dependency and the `autessa-cdk-maven-plugin`, one agent, one tool (`tools/lookup.as`), a firewall policy, a test file and `autessa.stages.yaml`. The agent is a few lines of Java:

```java
FirewallPolicy guard = p.firewallPolicy("guard").set("mode", "ENFORCE");

p.agent("OrderHelper")
    .instructions("You help customers check on their orders.")
    .model("small")
    .tools(lookup)
    .firewall(guard);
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

`diff` lists what a deploy would create, change or delete (here the tool, the agent and its firewall policy) and marks every change that gives anyone more access `WIDENS`. In CI, add `-Dautessa.failOnWiden=true` to fail the build on those.

Using Gradle? `gradle autessaInit -Pautessa.template=agent -Pautessa.name=order-helper`, then `gradle autessaTest`, `autessaDiff` and `autessaDeploy` with `-Pautessa.stage=dev`. See the [Gradle plugin](../gradle-plugin/README.md).

## Commands

`init`, `build`, `diff`, `deploy`, `rollback`, `deployments`, `pull`, `test`, `dev` and `chat`, the same in Maven (`mvn autessa-cdk:<command>`), Gradle (`gradle autessa<Command>`) and Java (`AutessaCommands`). `chat` talks to an agent with its tools running on your machine; it needs a developer key made by a company admin (the free key from [Get a free API key](https://builder.autessa.com/get-api-key), if you signed up yourself) or an API key with the "Run agents locally" permission, or `-Dautessa.models=stub` for stubbed replies.

## Learn more

- [CDK reference](../docs/cdk-reference.md): every construct, test files, the local runner, stages, diff output and refusals.
- [Maven plugin](../autessa-cdk-maven-plugin/README.md) and [Gradle plugin](../gradle-plugin/README.md): options and CI.
- A complete project: [examples/cdk-project](../examples/cdk-project).
