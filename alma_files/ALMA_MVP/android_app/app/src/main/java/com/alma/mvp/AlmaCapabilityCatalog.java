package com.alma.mvp;

public final class AlmaCapabilityCatalog {

    private AlmaCapabilityCatalog() {}

    public static String describe() {
        return String.join("\n",
            "hora: consultar reloj local y zonas horarias.",
            "clima: consultar datos meteorologicos por ciudad o ubicacion actual.",
            "ubicacion: consultar posicion actual con permiso del dispositivo.",
            "memoria: recuperar recuerdos existentes.",
            "conversacion: razonar, traducir y explicar.",
            "alarma: programar tareas solicitadas por el usuario.",
            "radio: reproducir emisoras compatibles.",
            "vision: interpretar imagenes recibidas.",
            "aclaracion: resolver dudas con el usuario.",
            "La disponibilidad debe comprobarse al ejecutar.",
            "Nunca afirmar un resultado sin verificarlo.",
            "No modificar permisos ni sistemas de seguridad.",
            "No inventar herramientas inexistentes.",
            "Si una herramienta falla, buscar alternativas seguras."
        );
    }

    public static boolean isReadOnly(String kind) {
        return "hora".equals(kind)
            || "clima".equals(kind)
            || "ubicacion".equals(kind)
            || "conversacion".equals(kind);
    }
}
