# Local test runner conformance project

One project and one test file that every Autessa CDK's local test runner must pass, so the CDK's `test` command
means the same thing in TypeScript, Python and Java. Each CDK repo keeps an identical copy under its own test folder.

Agent runs (`run: <Agent>` with `inputs.message`) are covered on stubs here. Runs on Autessa's models (`models: autessa`) need a fake model-turn server, so each CDK tests those in its own suite against the model-turn failure messages and the loop rules (tool call, then reply; `maxIterations`; blocked turns).
