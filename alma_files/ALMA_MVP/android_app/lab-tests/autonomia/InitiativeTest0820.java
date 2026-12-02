import com.alma.mvp.AlmaPendingQuestions;
import java.nio.file.Files;
import java.time.*;

public class InitiativeTest0820 {
    static void check(boolean ok) {
        if (!ok) throw new AssertionError("Prueba fallida");
    }

    public static void main(String[] args) throws Exception {
        var file = Files.createTempDirectory("alma-test")
            .resolve("questions.properties");
        var q = new AlmaPendingQuestions(file);
        var zone = ZoneId.of("America/Argentina/Buenos_Aires");
        long now = Instant.parse("2026-12-02T15:00:00Z").toEpochMilli();

        check(q.offer("Primera pregunta"));
        check(q.offer("Segunda pregunta"));

        check(q.claimForConversation(now,false,false,zone)==null);
        check(q.claimForConversation(now,true,true,zone)==null);
        check(q.claimForConversation(now-21600000L,true,false,zone)==null);
        System.out.println("AUTORIZACION Y HORARIOS: OK");

        check("Primera pregunta".equals(
            q.claimForConversation(now,true,false,zone)));

        check(q.answer("Primera respuesta"));
        q = new AlmaPendingQuestions(file);

        check(q.claimForConversation(now+60000L,true,false,zone)==null);
        System.out.println("CONTROL DE INTERRUPCIONES: OK");

        check("Segunda pregunta".equals(
            q.claimForConversation(now+86400000L,true,false,zone)));
        System.out.println("CONTINUIDAD Y PERSISTENCIA: OK");
    }
}
