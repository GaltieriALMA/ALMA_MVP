import com.alma.mvp.AlmaPendingQuestions;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;

public class InitiativeTest {

    public static void main(String[] args)
            throws Exception {

        var q = new AlmaPendingQuestions(
            Path.of(args[0]));

        var zone = ZoneId.of(
            "America/Argentina/Buenos_Aires");

        long night = Instant.parse(
            "2026-12-02T06:00:00Z").toEpochMilli();

        long day = Instant.parse(
            "2026-12-02T14:00:00Z").toEpochMilli();

        q.offer("Tengo una consulta para vos.");

        if (q.claimForConversation(
                night, true, false, zone) != null)
            throw new AssertionError("Horario incorrecto");

        System.out.println("DESCANSO RESPETADO");

        if (q.claimForConversation(
                day, true, true, zone) != null)
            throw new AssertionError("Interrupcion");

        System.out.println("USUARIO OCUPADO RESPETADO");

        if (q.claimForConversation(
                day, false, false, zone) != null)
            throw new AssertionError("Sin permiso");

        System.out.println("PERMISO RESPETADO");

        if (q.claimForConversation(
                day, true, false, zone) == null)
            throw new AssertionError("Pregunta perdida");

        System.out.println("INICIATIVA AUTORIZADA");

        if (q.claimForConversation(
                day + 60000, true, false, zone) != null)
            throw new AssertionError("Pregunta repetida");

        System.out.println("REPETICION EVITADA");
        System.out.println("EXAMEN APROBADO");
    }
}
