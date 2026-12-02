import com.alma.mvp.AlmaRecoveryPolicy;
import java.util.concurrent.atomic.AtomicInteger;

public class RecoveryTest {

    public static void main(String[] args)
            throws Exception {

        var policy = new AlmaRecoveryPolicy();
        var attempts = new AtomicInteger();

        String result = policy.attempt(() ->
            attempts.incrementAndGet() == 1
                ? "No pude consultar el clima"
                : "Temperatura: 25 grados");

        if (!AlmaRecoveryPolicy.successful(result)
                || attempts.get() != 2)
            throw new AssertionError("Fallo recuperacion");

        System.out.println("ERROR TEMPORAL RECUPERADO");

        policy.attempt(() -> {
            attempts.incrementAndGet();
            return "No pude consultar el clima";
        });

        if (attempts.get() != 3)
            throw new AssertionError("Limite incorrecto");

        System.out.println("LIMITE DE REINTENTOS APROBADO");

        var other = new AlmaRecoveryPolicy();

        other.attempt(() -> {
            attempts.incrementAndGet();
            return "Necesito conocer la ciudad";
        });

        if (attempts.get() != 4)
            throw new AssertionError("Reintento innecesario");

        System.out.println("ACLARACION RESPETADA");
        System.out.println("EXAMEN DE RECUPERACION APROBADO");
    }
}
