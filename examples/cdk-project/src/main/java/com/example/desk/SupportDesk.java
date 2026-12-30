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

package com.example.desk;

import com.autessa.cdk.Agent;
import com.autessa.cdk.AutessaProject;
import com.autessa.cdk.ColumnType;
import com.autessa.cdk.Grant;
import com.autessa.cdk.Project;
import com.autessa.cdk.Table;
import com.autessa.cdk.Tool;
import com.autessa.cdk.Variable;
import java.util.Map;

/**
 * A support desk: a tickets table, a triage tool, an agent with its firewall config, a phone number,
 * and who may use what.
 *
 * <pre>
 * mvn autessa-cdk:build
 * mvn autessa-cdk:diff   -Dautessa.stage=dev
 * mvn autessa-cdk:deploy -Dautessa.stage=dev
 * </pre>
 */
public class SupportDesk implements AutessaProject {

  @Override
  public Project define() {
    Project p = Project.create("support-desk").description("Tickets, triage and a phone line");

    Variable model = p.variable("model").defaultValue("small");
    Variable greeting = p.variable("greeting").defaultValue("Thanks for calling!");

    Table tickets =
        p.table("tickets")
            .name("SupportTickets")
            .column("subject", ColumnType.SHORT_TEXT, c -> c.nullable(false))
            .column("body", ColumnType.LONG_TEXT, c -> c.sensitive())
            .select("queue", "billing", "general")
            .vectorize("body");

    Tool triage =
        p.tool("triage")
            .description("Sorts a new ticket into the billing or general queue")
            .source("tools/triage.as")
            .inputSchema("{\"type\":\"object\",\"properties\":{\"subject\":{\"type\":\"string\"}},\"required\":[\"subject\"]}")
            // Stops a result that has hidden instructions for the agent in it.
            .toolCallChecks(Map.of("promptInjectionInResults", "BLOCK"));

    Agent agent =
        p.agent("support")
            .instructions("You help customers with billing questions. Keep answers short.")
            .model(model.ref())
            .greeting(greeting.ref())
            .tools(triage)
            .knowledge(tickets)
            // Stops a message that tries to give the agent new instructions. Every setting that isn't here only records, or is off.
            .firewall(Map.of("userInputs", Map.of("promptInjection", "BLOCK")));

    p.phoneNumber("main-line").areaCode("206").routeTo(agent);

    p.grant("developers-use-agent").companyRole("Developer").on(agent).level(Grant.Level.USE);
    p.grant("developers-view-tickets").companyRole("Developer").on(tickets).level(Grant.Level.VIEW);
    return p;
  }
}
