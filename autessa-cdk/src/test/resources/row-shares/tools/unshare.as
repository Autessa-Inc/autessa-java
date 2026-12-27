const l = autessa.autessadb.shares.list({ tableId: '{{ref:Requests}}', groupKey: variables.get('key') });
const r = autessa.autessadb.shares.unshare({ tableId: '{{ref:Requests}}', shareId: l.data.shares[0].id });
response.setResponse(JSON.stringify(r));
