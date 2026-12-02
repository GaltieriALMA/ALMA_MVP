import com.alma.mvp.AlmaPendingQuestions;
import java.nio.file.Path;

public class NoRepeatTest {

    public static void main(String[] args)
            throws Exception {

        var q = new AlmaPendingQuestions(
            Path.of(args[0]));

        q.offer("Que ciudad de Espana preferis?");
        q.answer("Madrid");

        if (q.offer("¿Qué ciudad de España preferís?"))
            throw new AssertionError("Pregunta repetida");

        if (!q.offer("Que ciudad de Japon preferis?"))
            throw new AssertionError("Nueva duda rechazada");

        System.out.println("PREGUNTA APRENDIDA NO REPETIDA");
        System.out.println("NUEVA INQUIETUD ACEPTADA");
        System.out.println("EXAMEN APROBADO");
    }
}
