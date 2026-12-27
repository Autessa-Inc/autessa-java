const r = autessa.autessadb.query.getData({ tableId: '{{ref:Requests}}' });
response.setResponse(JSON.stringify({ n: r.data.rows.length }));
