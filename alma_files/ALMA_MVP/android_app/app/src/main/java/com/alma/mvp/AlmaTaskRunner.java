package com.alma.mvp;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

public final class AlmaTaskRunner {

    public static final class Result {

        public final boolean success;
        public final String text;

        public Result(boolean success, String text) {
            this.success = success;
            this.text = text;
        }
    }

    public static List<Result> execute(
            List<Callable<Result>> tasks) {
        return execute(tasks, null);
    }

    public static List<Result> execute(
            List<Callable<Result>> tasks,
            java.util.function.Consumer<Result> observer) {

        if (tasks.size() > 12)
            throw new IllegalArgumentException(
                "Limite de tareas superado");

        List<Result> results = new ArrayList<>();

        for (Callable<Result> task : tasks) {
            try {
                Result result = task.call();

                if (result == null)
                    result = new Result(false,
                        "Resultado no verificado");

                results.add(result);

            } catch (Exception e) {
                results.add(new Result(false,
                    "Tarea no completada: "
                    + e.getClass().getSimpleName()));
            }
            if (observer != null)
                observer.accept(results.get(results.size()-1));
        }

        return results;
    }
}
