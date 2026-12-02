import com.alma.mvp.AlmaPendingQuestions;
import java.nio.file.Path;

public class QuestionTest {

    public static void main(String[] args)
            throws Exception {

        Path file = Path.of(args[0]);

        var q = new AlmaPendingQuestions(file);

        String question =
            "Como preferis que consulte el clima de un pais?";

        if (!q.offer(question))
            throw new AssertionError("Pregunta no guardada");

        if (q.offer(question))
            throw new AssertionError("Pregunta duplicada");

        System.out.println("PREGUNTA GUARDADA");

        q.defer(2000);

        q = new AlmaPendingQuestions(file);

        if (q.ready(1000) != null)
            throw new AssertionError("Interrupcion prematura");

        if (!question.equals(q.ready(2000)))
            throw new AssertionError("Pregunta perdida");

        System.out.println("PREGUNTA RECUPERADA");
        System.out.println("APLAZAMIENTO RESPETADO");

        q.resolve();

        if (q.ready(3000) != null)
            throw new AssertionError("Pregunta repetida");

        System.out.println("EXAMEN DE INICIATIVA APROBADO");
    }
}
