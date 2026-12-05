package app;

import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;

/** The command table: options each command accepts and the handler that runs it. */
final class Commands {
    record Spec(Set<String> options, boolean mutates, BiFunction<Ledger, Args, String> handler) {}

    private static final Map<String, Spec> SPECS = Map.ofEntries(
            Map.entry("customer add", new Spec(Set.of("id", "name", "country"), true, (l, a) ->
                    l.addCustomer(a.required("id"), a.required("name"), a.required("country")).row() + "\n")),
            Map.entry("customer update", new Spec(Set.of("id", "name", "country"), true, (l, a) ->
                    l.updateCustomer(a.required("id"), a.optional("name"), a.optional("country")).row() + "\n")),
            Map.entry("customer delete", new Spec(Set.of("id"), true, (l, a) -> {
                l.deleteCustomer(a.required("id"));
                return "";
            })),
            Map.entry("customer show", new Spec(Set.of("id"), false, (l, a) -> l.customer(a.required("id")).row() + "\n")),
            Map.entry("customer list", new Spec(Set.of(), false, (l, a) -> l.listCustomers())),
            Map.entry("product add", new Spec(Set.of("sku", "name", "price", "stock"), true, (l, a) ->
                    l.addProduct(a.required("sku"), a.required("name"), a.required("price"), a.required("stock")).row() + "\n")),
            Map.entry("product update", new Spec(Set.of("sku", "name", "price", "stock"), true, (l, a) ->
                    l.updateProduct(a.required("sku"), a.optional("name"), a.optional("price"), a.optional("stock")).row() + "\n")),
            Map.entry("product delete", new Spec(Set.of("sku"), true, (l, a) -> {
                l.deleteProduct(a.required("sku"));
                return "";
            })),
            Map.entry("product show", new Spec(Set.of("sku"), false, (l, a) -> l.product(a.required("sku")).row() + "\n")),
            Map.entry("product list", new Spec(Set.of(), false, (l, a) -> l.listProducts())),
            Map.entry("customer tier", new Spec(Set.of("id"), false, (l, a) -> l.tier(a.required("id")))),
            Map.entry("coupon add", new Spec(Set.of("code", "percent", "expires"), true, (l, a) ->
                    l.addCoupon(a.required("code"), a.required("percent"), a.required("expires")).row() + "\n")),
            Map.entry("promo add", new Spec(Set.of("sku", "buy", "free"), true, (l, a) ->
                    l.addPromo(a.required("sku"), a.required("buy"), a.required("free")).row() + "\n")),
            Map.entry("order create", new Spec(Set.of("customer", "date", "line", "coupon"), true, (l, a) -> {
                if (a.all("line").isEmpty()) throw new UsageException("at least one --line is required");
                return l.createOrder(a.required("customer"), a.required("date"), a.all("line"), a.optional("coupon")).id() + "\n";
            })),
            Map.entry("order return", new Spec(Set.of("id", "line", "date"), true, (l, a) -> {
                if (a.all("line").isEmpty()) throw new UsageException("at least one --line is required");
                CreditNote n = l.returnUnits(a.required("id"), a.all("line"), a.required("date"));
                return n.id() + "\t" + n.amount() + "\n";
            })),
            Map.entry("statement", new Spec(Set.of("customer", "month"), false, (l, a) ->
                    l.statement(a.required("customer"), a.required("month")))),
            Map.entry("order pay", transition(Status.PAID)),
            Map.entry("order ship", transition(Status.SHIPPED)),
            Map.entry("order cancel", transition(Status.CANCELLED)),
            Map.entry("order show", new Spec(Set.of("id"), false, (l, a) -> l.showOrder(a.required("id")))),
            Map.entry("order list", new Spec(Set.of("customer"), false, (l, a) -> l.listOrders(a.optional("customer")))));

    private static Spec transition(Status target) {
        return new Spec(Set.of("id"), true, (l, a) -> {
            Order o = l.transition(a.required("id"), target);
            return o.id() + "\t" + o.status.label() + "\n";
        });
    }

    static Spec spec(String command) {
        Spec spec = SPECS.get(command);
        if (spec == null) throw new UsageException("unknown command: " + command);
        return spec;
    }
}
