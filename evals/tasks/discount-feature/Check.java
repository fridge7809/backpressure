import java.util.List;
import shop.PriceCalculator;
import shop.PriceCalculator.Line;

/** Hidden acceptance test for the discount-feature task. */
public class Check {
    public static void main(String[] args) {
        PriceCalculator p = new PriceCalculator();
        List<Line> small = List.of(new Line("a", 1000, 2));
        List<Line> big = List.of(new Line("b", 2999, 2));
        expect(2495, p.total(small));
        expect(2495, p.total(small, null));
        expect(2495, p.total(small, "NOPE"));
        expect(1800 + 495, p.total(small, "SAVE10"));
        expect(1500 + 495, p.total(small, "FLAT500"));
        expect(2000, p.total(small, "FREESHIP"));
        expect(5998 - 599, p.total(big, "SAVE10"));
        expect(495, p.total(List.of(new Line("c", 100, 1)), "FLAT500"));
        System.out.println("check ok");
    }

    static void expect(int want, int got) {
        if (want != got) {
            System.out.println("expected " + want + " got " + got);
            System.exit(1);
        }
    }
}
