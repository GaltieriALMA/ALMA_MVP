import com.alma.mvp.AlmaLearningStore;
import java.nio.file.Path;

public class PersistentTest {

    public static void main(String[] args)
            throws Exception {

        var store = new AlmaLearningStore(
            Path.of(args[0]));

        if (args[1].equals("guardar")) {
            store.register("hora", true);
            store.register("clima", false);
            store.register("clima", true);
            System.out.println("EXPERIENCIAS GUARDADAS");
        } else {
            String result = store.describe("clima");

            if (!result.equals("clima: 1 exitos, 1 fallos"))
                throw new AssertionError(result);

            System.out.println(store.describe("hora"));
            System.out.println(result);
            System.out.println("MEMORIA PERSISTENTE APROBADA");
        }
    }
}
