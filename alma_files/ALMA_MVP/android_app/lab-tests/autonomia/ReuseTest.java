import com.alma.mvp.AlmaPendingQuestions;
import java.nio.file.Path;

public class ReuseTest {

    public static void main(String[] args)
            throws Exception {

        Path file = Path.of(args[0]);

        var q = new AlmaPendingQuestions(file);

        q.offer("¿Qué ciudad de España preferís?");
        q.answer("Madrid");

        q = new AlmaPendingQuestions(file);

        String answer = q.learnedAnswerFor(
            "Que ciudad de Espana preferis");

        if (!"Madrid".equals(answer))
            throw new AssertionError("Conocimiento perdido");

        System.out.println("CONOCIMIENTO RECUPERADO");

        if (q.learnedAnswerFor(
                "Que ciudad de Japon preferis") != null)
            throw new AssertionError("Asociacion incorrecta");

        System.out.println("PREGUNTAS DIFERENTES DISTINGUIDAS");
        System.out.println("REUTILIZACION APROBADA");
    }
}
