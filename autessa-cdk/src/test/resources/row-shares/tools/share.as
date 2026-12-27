const r = autessa.autessadb.shares.share({ tableId: '{{ref:Requests}}', groupKey: variables.get('key'), role: variables.get('role'),
  principals: [{ type: 'TEAM', teamName: variables.get('team') }] });
response.setResponse(JSON.stringify(r));
