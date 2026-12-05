Add a `restock` command to `OrderService.process` in src/main/java/shop/OrderService.java.

`process("restock", item, qty, vip, express)` adds `qty` to the stock of `item` and returns `"restocked"`.
A `qty` of 0 or less returns `"bad-qty"` and leaves the stock unchanged. Like the other commands, the result is
appended to the history.

Keep the change to what the task needs.
