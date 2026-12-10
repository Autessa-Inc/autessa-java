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

package com.autessa.cdk;

import java.util.List;
import java.util.Map;

/** A small but complete project used by the tests. */
public class SampleProject implements AutessaProject {

  @Override
  public Project define() {
    Project p = Project.create("support-desk").description("Support desk demo");
    Variable model = p.variable("model").defaultValue("small");
    Variable greeting = p.variable("greeting").defaultValue("Hello!");
    Variable owner = p.variable("ownerEmail").defaultValue("owner@example.com").sensitive();

    Table tickets =
        p.table("tickets")
            .name("SupportTickets")
            .column("subject", ColumnType.SHORT_TEXT, c -> c.nullable(false))
            .column("body", ColumnType.LONG_TEXT, c -> c.sensitive())
            .select("status", "OPEN", "CLOSED")
            .index(false, "status")
            .vectorize("body")
            .knowledgeBase(true);
    p.type("Order").description("An order line").source("types/order.as");
    Tool triage =
        p.tool("triage")
            .description("Sorts a new ticket into a queue")
            .source("tools/triage.as")
            .inputSchema("{\"type\":\"object\",\"properties\":{\"subject\":{\"type\":\"string\"}}}");
    FirewallPolicy strict = p.firewallPolicy("strict").set("mode", "ENFORCE").set("profile", "balanced");
    Agent support =
        p.agent("support")
            .instructions("You help customers with billing questions. Be brief.")
            .model(model.ref())
            .greeting(greeting.ref())
            .tools(triage)
            .knowledge(tickets)
            .firewallPolicy(strict);
    p.app("portal").dir("apps/portal").buildDir("apps/portal/dist").entry("index.html").agents(support).tables(tickets);
    p.phoneNumber("main-line").areaCode("206").routeTo(support).greeting("Thanks for calling. ${var.greeting}");
    SecretRef crm = p.secret("crm-token", "CRM_API_TOKEN");
    p.phoneNumber("byo-agent").areaCode("415").routeToExternalAgent("wss://agent.example.com/calls", "TEXT", crm);
    p.phoneNumber("existing").number("+12065550100")
        .routeToExternalAgent(PhoneNumber.externalAgent("wss://agent.example.com/audio", "AUDIO")
            .authSecretName("AGENT_SOCKET_TOKEN").firewall(true).redactAfterCall(true));
    Role agents = p.role("support-agents").name("Support agents").permissions("TICKETS_READ");
    p.grant("agents-use-support").companyRole("Support agents").on(support).level(Grant.Level.USE);
    p.grant("owner-admin").member(owner).on(tickets).level(Grant.Level.ADMIN);
    tickets.rowLevelSecurity("own-rows", List.of(Table.Operation.READ), Map.of("column", "ownerEmail", "equals", "{{user.email}}"), agents);
    p.apiKeyScope("website").name("Website widget").allow(support, "USE");
    return p;
  }
}
