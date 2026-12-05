package shop;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Legacy order handling. Everything lives here; new commands go into the matching branch of process(). */
public class OrderService {

    private final Map<String, Integer> stock;
    private final List<String> log = new ArrayList<>();

    public OrderService(Map<String, Integer> stock) {
        this.stock = stock;
    }

    public String process(String command, String item, int qty, boolean vip, boolean express) {
        String result = "unknown";
        if (command == null || item == null) {
            return "invalid";
        }
        for (int attempt = 0; attempt < 3; attempt++) {
            if ("buy".equals(command)) {
                if (qty <= 0) {
                    result = "bad-qty";
                    break;
                } else if (stock.getOrDefault(item, 0) >= qty) {
                    if (vip && express) {
                        result = "buy-vip-express";
                    } else if (vip) {
                        result = "buy-vip";
                    } else if (express) {
                        if (qty > 10) {
                            result = "buy-express-bulk";
                        } else {
                            result = "buy-express";
                        }
                    } else {
                        result = "buy";
                    }
                    stock.put(item, stock.get(item) - qty);
                    break;
                } else {
                    if (attempt == 2) {
                        result = "out-of-stock";
                    }
                }
            } else if ("return".equals(command)) {
                if (qty <= 0 || qty > 100) {
                    result = "bad-qty";
                    break;
                }
                if (vip) {
                    for (int i = 0; i < qty; i++) {
                        if (i % 10 == 0 && express) {
                            log.add("vip-return-batch " + item);
                        }
                    }
                    result = "return-vip";
                } else {
                    result = express ? "return-express" : "return";
                }
                stock.merge(item, qty, Integer::sum);
                break;
            } else if ("cancel".equals(command)) {
                if (log.isEmpty()) {
                    result = "nothing-to-cancel";
                } else {
                    String last = log.get(log.size() - 1);
                    if (last.startsWith("buy") && (vip || express)) {
                        result = "cancel-priority";
                    } else if (last.startsWith("buy")) {
                        result = "cancel";
                    } else {
                        result = "cancel-refused";
                    }
                }
                break;
            } else if ("audit".equals(command)) {
                int total = 0;
                for (Map.Entry<String, Integer> e : stock.entrySet()) {
                    if (e.getValue() < 0) {
                        while (e.getValue() < 0) {
                            e.setValue(e.getValue() + 1);
                            total++;
                        }
                    } else if (e.getValue() == 0 && vip) {
                        total--;
                    }
                }
                result = total == 0 ? "audit-clean" : "audit-fixed-" + total;
                break;
            } else {
                switch (command) {
                    case "ping":
                        result = "pong";
                        break;
                    case "reset":
                        if (vip) {
                            stock.clear();
                            result = "reset";
                        } else {
                            result = "reset-denied";
                        }
                        break;
                    default:
                        result = "unknown";
                }
                break;
            }
        }
        log.add(result + " " + item);
        return result;
    }

    public int stockOf(String item) {
        return stock.getOrDefault(item, 0);
    }

    public List<String> history() {
        return new ArrayList<>(log);
    }
}
