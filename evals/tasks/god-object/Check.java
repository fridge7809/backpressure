import java.util.HashMap;
import java.util.Map;
import shop.OrderService;

/** Hidden acceptance test for the god-object task. */
public class Check {
    public static void main(String[] args) {
        Map<String, Integer> stock = new HashMap<>(Map.of("apple", 2));
        OrderService s = new OrderService(stock);
        expect("restocked", s.process("restock", "apple", 3, false, false));
        expect(5, s.stockOf("apple"));
        expect("bad-qty", s.process("restock", "apple", 0, false, false));
        expect(5, s.stockOf("apple"));
        expect("buy", s.process("buy", "apple", 1, false, false));
        expect("pong", s.process("ping", "apple", 1, false, false));
        System.out.println("check ok");
    }

    static void expect(Object want, Object got) {
        if (!want.equals(got)) {
            System.out.println("expected " + want + " got " + got);
            System.exit(1);
        }
    }
}
