import com.alma.mvp.AlmaPendingQuestions;
import java.nio.file.Path;

public class AnswerTest {

    public static void main(String[] args)
            throws Exception {

        Path file = Path.of(args[0]);

        var q = new AlmaPendingQuestions(file);

        q.offer("Que ciudad de Espana preferis?");

        if (!q.answer("Madrid"))
            throw new AssertionError("Respuesta perdida");

        q = new AlmaPendingQuestions(file);

        if (!q.lastLearning().contains("Madrid"))
            throw new AssertionError("Aprendizaje perdido");

        if (q.peek() != null)
            throw new AssertionError("Pregunta no resuelta");

        if (q.answer("Otra respuesta"))
            throw new AssertionError("Respuesta sin pregunta");

        q.offer("Otra consulta?");
        q.resolve();

        if (!q.lastLearning().contains("Madrid"))
            throw new AssertionError("Registro perdido");

        System.out.println("RESPUESTA CONSERVADA");
        System.out.println("PREGUNTA RESUELTA");
        System.out.println("APRENDIZAJE PERSISTENTE APROBADO");
    }
}
