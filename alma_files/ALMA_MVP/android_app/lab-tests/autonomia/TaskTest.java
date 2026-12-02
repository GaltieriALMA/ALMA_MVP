import com.alma.mvp.AlmaTaskRunner;
import java.util.List;

public class TaskTest {

    public static void main(String[] args) {

        var results = AlmaTaskRunner.execute(List.of(
            () -> new AlmaTaskRunner.Result(true, "Hora"),
            () -> { throw new Exception("Fallo simulado"); },
            () -> new AlmaTaskRunner.Result(true, "Traduccion"),
            () -> new AlmaTaskRunner.Result(true, "Historia")
        ));

        if (results.size() != 4
            || !results.get(0).success
            || results.get(1).success
            || !results.get(2).success
            || !results.get(3).success)
            throw new AssertionError("Prueba fallida");

        for (var r : results)
            System.out.println(
                (r.success ? "OK: " : "ERROR: ") + r.text);

        System.out.println("RECUPERACION ANTE FALLOS APROBADA");
    }
}
