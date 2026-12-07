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
    }
}
