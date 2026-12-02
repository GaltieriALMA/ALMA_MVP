import com.alma.mvp.AlmaPendingQuestions;
import java.nio.file.Path;

public class MultiLearningTest {

    public static void main(String[] args)
            throws Exception {

        Path file = Path.of(args[0]);

        var q = new AlmaPendingQuestions(file);

        if (!q.offer("Que ciudad de Espana preferis?")
                || !q.answer("Madrid"))
            throw new AssertionError("Espana");

        if (!q.offer("Que ciudad de Japon preferis?")
                || !q.answer("Tokio"))
            throw new AssertionError("Japon");

        if (!q.offer("Que ciudad de China preferis?")
                || !q.answer("Pekin"))
            throw new AssertionError("China");

        q = new AlmaPendingQuestions(file);

        String[][] expected = {
            {"Espana", "Madrid"},
            {"Japon", "Tokio"},
            {"China", "Pekin"}
        };

        for (String[] item : expected) {

            String question =
                "Que ciudad de " + item[0] + " preferis?";

            if (!item[1].equals(
                    q.learnedAnswerFor(question)))
                throw new AssertionError(
                    "Conocimiento perdido");

            if (q.offer(question))
                throw new AssertionError(
                    "Pregunta repetida");

            System.out.println(
                item[0] + ": " + item[1] + " OK");
        }

        System.out.println("CONOCIMIENTOS CONSERVADOS");
        System.out.println("MEMORIA ACUMULATIVA APROBADA");
    }
}
