package com.alma.mvp;
import java.nio.file.*;
public class AlmaPendingQuestionsCheck {
    static void check(boolean x){if(!x) throw new AssertionError();}
    public static void main(String[] args) throws Exception {
        Path p=Files.createTempDirectory("alma-test").resolve("questions.properties");
        AlmaPendingQuestions q=new AlmaPendingQuestions(p);
        check(q.offer("¿Qué prioridad?", "contexto"));
        check(q.offer("Otra consulta"));
        check(!q.answerIfCurrent("Otra consulta", "incorrecta"));
        check(q.discardIfCurrent("¿Qué prioridad?"));
        check(!q.offer("Que prioridad"));
        check("Otra consulta".equals(q.peek()));
        check(q.answerIfCurrent("Otra consulta", "Respuesta real"));
        check(q.peek()==null);
        check("Respuesta real".equals(q.learnedAnswerFor("Otra consulta")));
        check(q.beginReview(1000000000L));
        q=new AlmaPendingQuestions(p);
        check(!q.beginReview(1000000001L));
        check(q.beginReview(1021600000L));
        check(!q.offer("Otra consulta"));
        check(q.lastLearning().contains("Respuesta real"));
        check(Files.readString(p).contains("closed_context."));
        System.out.println("14 comprobaciones Java aprobadas");
        Path f = Files.createTempDirectory("alma-motive").resolve("questions.properties");
        javax.crypto.KeyGenerator generator = javax.crypto.KeyGenerator.getInstance("AES");
        generator.init(256);
        javax.crypto.SecretKey key = generator.generateKey();

        AlmaPendingQuestions.Transform enc =
            (v, purpose) -> MemoryCrypto.encryptWithKey(v, purpose, key);

        AlmaPendingQuestions.Transform dec =
            (v, purpose) -> MemoryCrypto.decryptWithKey(v, purpose, key);

        AlmaPendingQuestions m = new AlmaPendingQuestions(f, enc, dec);

        check(!m.offerInitiative("Consulta", ""));
        check(m.offerInitiative("Consulta", "Mejorar recordatorios"));
        check("Mejorar recordatorios".equals(m.peekReason()));

        m = new AlmaPendingQuestions(f, enc, dec);
        check("Consulta".equals(m.peek()));
        check("Mejorar recordatorios".equals(m.peekReason()));

        check(!Files.readString(f).contains("Mejorar recordatorios"));
        check(Files.readString(f).contains("ALMAENC1"));

        AlmaPendingQuestions blocked = new AlmaPendingQuestions(f);
        boolean rejected = false;

        try {
            blocked.peekReason();
        } catch (java.io.IOException e) {
            rejected = true;
        }

        check(rejected);
        check("Mejorar recordatorios".equals(m.peekReason()));

        System.out.println("4 CONTROLES DE CIFRADO APROBADOS");

        check(m.discardIfCurrent("Consulta"));
        check(m.peekReason() == null);
        check(!m.offerInitiative("Consulta", "Otro motivo"));

        check(m.offer("Pregunta anterior"));
        check(m.peekReason() == null);

        System.out.println("10 PRUEBAS DE MOTIVACION APROBADAS");

    }
}
