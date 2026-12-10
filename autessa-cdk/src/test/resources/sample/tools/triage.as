// Sorts a new ticket into a queue.
function main(input) {
  return { queue: input.subject.includes("refund") ? "billing" : "general" };
}
