const r = autessa.autessadb.query.insert({ tableId: '{{ref:Requests}}', values: { request_id: { columnType: 'SHORT_TEXT', textValue: variables.get('key') } } });
response.setResponse(JSON.stringify(r));
