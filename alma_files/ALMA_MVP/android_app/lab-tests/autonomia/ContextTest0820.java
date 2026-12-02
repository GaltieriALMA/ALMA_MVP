import com.alma.mvp.AlmaPendingQuestions;
import java.nio.file.Files;

public class ContextTest0820 {
    static void check(boolean ok) {
        if (!ok) throw new AssertionError("Prueba fallida");
    }

    public static void main(String[] args) throws Exception {
        var file = Files.createTempDirectory("alma-test")
            .resolve("questions.properties");

        var q = new AlmaPendingQuestions(file);

        check(q.offer("Que ciudad de Estados Unidos?", "Consultar hora"));
        check(q.offer("Que ciudad de Canada?", "Consultar clima"));

        q = new AlmaPendingQuestions(file);

        check("Consultar hora".equals(q.peekContext()));
        System.out.println("CONTEXTO PERSISTENTE: OK");

        check(q.answer("Miami"));
        check("Consultar clima".equals(q.peekContext()));
        check(q.answer("Toronto"));

        check("Miami".equals(q.learnedAnswerFor("Que ciudad de Estados Unidos?")));
        check("Toronto".equals(q.learnedAnswerFor("Que ciudad de Canada?")));

        System.out.println("APRENDIZAJE INDEPENDIENTE: OK");

        check(q.peek() == null);
        check(q.peekContext() == null);

        check(q.offer("Pregunta anterior"));
        check(q.peekContext() == null);

        System.out.println("COMPATIBILIDAD DE MEMORIA: OK");
    }
}
