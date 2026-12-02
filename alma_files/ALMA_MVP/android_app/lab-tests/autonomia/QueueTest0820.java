import com.alma.mvp.AlmaPendingQuestions;
import java.nio.file.Files;

public class QueueTest0820 {
    static void check(boolean ok) {
        if (!ok) throw new AssertionError("Prueba fallida");
    }

    public static void main(String[] args) throws Exception {
        var file = Files.createTempDirectory("alma-test")
            .resolve("questions.properties");

        var q = new AlmaPendingQuestions(file);

        for (int i = 0; i < 16; i++)
            check(q.offer("Pregunta " + i));

        check(!q.offer("Pregunta 16"));
        check(!q.offer("Pregunta 0"));

        q = new AlmaPendingQuestions(file);

        check(q.peek().equals("Pregunta 0"));
        check(q.answer("Respuesta aprendida"));
        check(q.learnedAnswerFor("Pregunta 0")
            .equals("Respuesta aprendida"));

        for (int i = 1; i < 16; i++) {
            check(q.peek().equals("Pregunta " + i));
            q.resolve();
        }

        check(q.peek() == null);
        check(!q.offer("Pregunta 0"));

        System.out.println("CAPACIDAD: OK");
        System.out.println("PERSISTENCIA: OK");
        System.out.println("ORDEN: OK");
        System.out.println("DUPLICADOS: OK");
        System.out.println("APRENDIZAJE: OK");
    }
}
