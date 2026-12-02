import com.alma.mvp.AlmaLearningMemory;

public class LearningTest {

    public static void main(String[] args) {

        var memory = new AlmaLearningMemory();

        memory.register("hora", true);
        memory.register("clima", false);
        memory.register("clima", true);
        memory.register("clima", true);

        if (!memory.describe("clima").equals(
                "clima: 2 exitos, 1 fallos"))
            throw new AssertionError("Registro incorrecto");

        System.out.println(memory.describe("hora"));
        System.out.println(memory.describe("clima"));
        System.out.println(memory.describe("radio"));

        System.out.println(
            "REGISTRO DE EXPERIENCIAS APROBADO");
    }
}
