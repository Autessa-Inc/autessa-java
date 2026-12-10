// Sorts a new ticket into a queue.
function main(input) {
  const s = (input.subject || "").toLowerCase();
  return { queue: s.includes("refund") || s.includes("charge") ? "billing" : "general" };
}
