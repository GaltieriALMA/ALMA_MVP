import com.alma.mvp.AlmaCountryClock;
import java.time.Instant;

public class CountryClockTest {
    public static void main(String[] args) {

        Instant now = Instant.parse(
            "2026-12-02T14:00:00Z");

        String[][] cases = {
            {"Argentina", "11:00"},
            {"Japon", "23:00"},
            {"China", "22:00"},
            {"Espana", "15:00"},
            {"Uruguay", "11:00"}
        };

        for (String[] c : cases) {
            String result =
                AlmaCountryClock.resolve(c[0], now);

            if (result == null || !result.contains(c[1]))
                throw new AssertionError(result);

            System.out.println(result);
        }

        if (!AlmaCountryClock.resolve("Estados Unidos", now)
                .startsWith("Necesito"))
            throw new AssertionError("Zona ambigua");

        if (AlmaCountryClock.resolve("Toronto", now) != null)
            throw new AssertionError("Ciudad confundida");

        if (!AlmaCountryClock.resolve("Japon",
                Instant.parse("2026-12-02T22:00:00Z"))
                .contains("03/12/2026"))
            throw new AssertionError("Fecha incorrecta");

        System.out.println("RELOJ MUNDIAL APROBADO");
    }
}
