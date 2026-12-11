package com.alma.mvp;

import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public class AlmaApiClient {
    public org.json.JSONArray planIntent(
            String message, String token) throws Exception {
        return planIntent(message, token, null, null);
    }

    public org.json.JSONArray planIntent(
            String message, String token,
            String userId, String sessionId) throws Exception {

        return planIntentDetailed(message, token, userId, sessionId, null, null)
            .getJSONArray("steps");
    }

    public JSONObject planIntentDetailed(String message, String token,
            String userId, String sessionId, String pending,
            String currentMessage) throws Exception {
        JSONObject payload = new JSONObject();
        payload.put("message", message);
        if (userId != null && sessionId != null) {
            payload.put("user_id", userId);
            payload.put("session_id", sessionId);
            if (currentMessage != null) payload.put("current_message", currentMessage);
            if (pending != null) payload.put("pending_question", pending);
        }
        JSONObject result = postReadOnly("/intent/plan", payload, token);
        org.json.JSONArray steps = result.getJSONArray("steps");
        if (steps.length() == 0 || steps.length() > 12)
            throw new IOException("Plan invalido");
        return result;
    }

    public JSONObject reviewInitiative(String userId, String sessionId,
            String pending, String lastLearning, String token) throws Exception {
        JSONObject payload = new JSONObject();
        payload.put("user_id", userId);
        payload.put("session_id", sessionId);
        if (pending != null) payload.put("pending", pending);
        payload.put("last_learning", lastLearning.length() > 2000
            ? lastLearning.substring(0, 2000) : lastLearning);
        return postReadOnly("/initiative/review", payload, token);
    }

    private JSONObject postReadOnly(String path, JSONObject payload, String token)
            throws Exception {
        if (token == null || token.trim().isEmpty())
            throw new IOException("Falta acceso a ALMA");

        HttpURLConnection c = (HttpURLConnection)
            new URL(ApiConfig.BASE_URL + path)
                .openConnection();

        try {
            c.setRequestMethod("POST");
            c.setConnectTimeout(90000);
            c.setReadTimeout(120000);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type",
                "application/json; charset=UTF-8");
            c.setRequestProperty("X-ALMA-API-Key", token);

            try (OutputStream out = c.getOutputStream()) {
                out.write(payload.toString()
                    .getBytes(StandardCharsets.UTF_8));
            }

            int status = c.getResponseCode();

            if (status != 200)
                throw new IOException(
                    "Interprete HTTP " + status);

            StringBuilder body = new StringBuilder();

            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(
                        c.getInputStream(),
                        StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null)
                    body.append(line);
            }

            return new JSONObject(body.toString());

        } finally {
            c.disconnect();
        }
    }

    public String chat(String userId, String sessionId, String message, String accessToken) throws Exception {
        return chat(userId, sessionId, message, accessToken, null);
    }

    public String chat(String userId, String sessionId, String message, String accessToken, String taskContext) throws Exception {
        URL url = new URL(ApiConfig.BASE_URL + "/chat");
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setRequestMethod("POST");
        connection.setConnectTimeout(90000);
        connection.setReadTimeout(120000);
        connection.setDoOutput(true);
        connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        if (accessToken == null || accessToken.trim().isEmpty()) {
            throw new IOException("ALMA access token missing");
        }
        connection.setRequestProperty("X-ALMA-API-Key", accessToken);

        JSONObject payload = new JSONObject();
        payload.put("user_id", userId);
        payload.put("session_id", sessionId);
        payload.put("message", message);
        if (taskContext != null && !taskContext.isEmpty())
            payload.put("task_context", taskContext);

        try (OutputStream out = connection.getOutputStream()) {
            out.write(payload.toString().getBytes(StandardCharsets.UTF_8));
        }

        int status = connection.getResponseCode();
        InputStream stream = status >= 200 && status < 300
                ? connection.getInputStream()
                : connection.getErrorStream();

        StringBuilder body = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) body.append(line);
        } finally {
            connection.disconnect();
        }

        if (status < 200 || status >= 300) {
            throw new IOException("ALMA API HTTP " + status + ": " + body);
        }

        return new JSONObject(body.toString()).getString("text");
    }
    public String chatWithImage(String userId, String sessionId, String message, String imageBase64, String mimeType, String accessToken) throws Exception {
        URL url = new URL(ApiConfig.BASE_URL + "/chat");
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setRequestMethod("POST");
        connection.setConnectTimeout(90000);
        connection.setReadTimeout(120000);
        connection.setDoOutput(true);
        connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        connection.setRequestProperty("X-ALMA-API-Key", accessToken);
        JSONObject payload = new JSONObject();
        payload.put("user_id", userId);
        payload.put("session_id", sessionId);
        payload.put("message", message);
        payload.put("image_base64", imageBase64);
        payload.put("mime_type", mimeType);
        try (OutputStream out = connection.getOutputStream()) { out.write(payload.toString().getBytes(StandardCharsets.UTF_8)); }
        int status = connection.getResponseCode();
        InputStream stream = status >= 200 && status < 300 ? connection.getInputStream() : connection.getErrorStream();
        StringBuilder body = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) { String line; while ((line = reader.readLine()) != null) body.append(line); } finally { connection.disconnect(); }
        if (status < 200 || status >= 300) throw new IOException("ALMA API HTTP " + status + ": " + body);
        return new JSONObject(body.toString()).getString("text");
    }

    public String chatWithFile(
            String userId,
            String sessionId,
            String message,
            String fileBase64,
            String fileName,
            String mimeType,
            String accessToken
    ) throws Exception {

        URL url = new URL(ApiConfig.BASE_URL + "/chat");
        HttpURLConnection connection =
                (HttpURLConnection) url.openConnection();

        connection.setRequestMethod("POST");
        connection.setConnectTimeout(90000);
        connection.setReadTimeout(120000);
        connection.setDoOutput(true);
        connection.setRequestProperty(
                "Content-Type",
                "application/json; charset=UTF-8"
        );

        if (accessToken == null || accessToken.trim().isEmpty()) {
            throw new IOException("ALMA access token missing");
        }

        connection.setRequestProperty(
                "X-ALMA-API-Key",
                accessToken
        );

        JSONObject payload = new JSONObject();
        payload.put("user_id", userId);
        payload.put("session_id", sessionId);
        payload.put("message", message);
        payload.put("file_base64", fileBase64);
        payload.put("file_name", fileName);
        payload.put("file_mime_type", mimeType);

        try (OutputStream out = connection.getOutputStream()) {
            out.write(
                    payload.toString().getBytes(StandardCharsets.UTF_8)
            );
        }

        int status = connection.getResponseCode();

        InputStream stream =
                status >= 200 && status < 300
                        ? connection.getInputStream()
                        : connection.getErrorStream();

        StringBuilder body = new StringBuilder();

        try (BufferedReader reader =
                     new BufferedReader(
                             new InputStreamReader(
                                     stream,
                                     StandardCharsets.UTF_8
                             )
                     )) {

            String line;

            while ((line = reader.readLine()) != null) {
                body.append(line);
            }

        } finally {
            connection.disconnect();
        }

        if (status < 200 || status >= 300) {
            throw new IOException(
                    "ALMA File HTTP " + status + ": " + body
            );
        }

        return new JSONObject(
                body.toString()
        ).getString("text");
    }

    public String transcribe(byte[] pcm16, String accessToken) throws Exception {
        if (pcm16 == null || pcm16.length == 0) {
            throw new IOException("Audio vacío");
        }

        if (accessToken == null || accessToken.trim().isEmpty()) {
            throw new IOException("ALMA access token missing");
        }

        URL url = new URL(ApiConfig.BASE_URL + "/transcribe");
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setRequestMethod("POST");
        connection.setConnectTimeout(30000);
        connection.setReadTimeout(60000);
        connection.setDoOutput(true);
        connection.setRequestProperty(
                "Content-Type",
                "application/json; charset=UTF-8"
        );
        connection.setRequestProperty(
                "X-ALMA-API-Key",
                accessToken
        );

        JSONObject payload = new JSONObject();
        payload.put(
                "audio_base64",
                java.util.Base64.getEncoder().encodeToString(pcm16)
        );
        payload.put("sample_rate", 16000);

        try (OutputStream out = connection.getOutputStream()) {
            out.write(
                    payload.toString().getBytes(StandardCharsets.UTF_8)
            );
        }

        int status = connection.getResponseCode();
        InputStream stream = status >= 200 && status < 300
                ? connection.getInputStream()
                : connection.getErrorStream();

        StringBuilder body = new StringBuilder();

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                body.append(line);
            }
        } finally {
            connection.disconnect();
        }

        if (status < 200 || status >= 300) {
            throw new IOException(
                    "ALMA Transcribe HTTP " + status + ": " + body
            );
        }

        return new JSONObject(body.toString()).getString("text");
    }

    public JSONObject searchYouTube(String query, String accessToken) throws Exception {
        URL url = new URL(ApiConfig.BASE_URL + "/youtube/search?q=" + java.net.URLEncoder.encode(query, "UTF-8"));
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setRequestMethod("GET");
        connection.setConnectTimeout(30000);
        connection.setReadTimeout(30000);

        if (accessToken == null || accessToken.trim().isEmpty()) {
            throw new IOException("ALMA access token missing");
        }

        connection.setRequestProperty("X-ALMA-API-Key", accessToken);

        int status = connection.getResponseCode();
        InputStream stream = status >= 200 && status < 300
                ? connection.getInputStream()
                : connection.getErrorStream();

        StringBuilder body = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) body.append(line);
        } finally {
            connection.disconnect();
        }

        if (status < 200 || status >= 300) {
            throw new IOException("ALMA YouTube HTTP " + status + ": " + body);
        }

        return new JSONObject(body.toString());
    }

        public byte[] tts(String text, String accessToken) throws Exception {
                    URL url = new URL(ApiConfig.BASE_URL + "/tts");
                            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
                                    connection.setRequestMethod("POST");
                                            connection.setConnectTimeout(90000);
                                                    connection.setReadTimeout(120000);
                                                            connection.setDoOutput(true);
                                                                    connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                                                                            connection.setRequestProperty("Accept", "audio/mpeg");

                                                                                    if (accessToken == null || accessToken.trim().isEmpty()) {
                                                                                                throw new IOException("ALMA access token missing");
                                                                                                        }

                                                                                                                connection.setRequestProperty("X-ALMA-API-Key", accessToken);

                                                                                                                        JSONObject payload = new JSONObject();
                                                                                                                                payload.put("text", text);

                                                                                                                                        try (OutputStream out = connection.getOutputStream()) {
                                                                                                                                                    out.write(payload.toString().getBytes(StandardCharsets.UTF_8));
                                                                                                                                                            }

                                                                                                                                                                    int status = connection.getResponseCode();
        long expectedBytes = connection.getContentLengthLong();
                                                                                                                                                                            InputStream stream = status >= 200 && status < 300
                                                                                                                                                                                            ? connection.getInputStream()
                                                                                                                                                                                                            : connection.getErrorStream();

                                                                                                                                                                                                                    ByteArrayOutputStream audio = new ByteArrayOutputStream();
                                                                                                                                                                                                                            byte[] buffer = new byte[4096];
                                                                                                                                                                                                                                    int read;

                                                                                                                                                                                                                                            try {
                                                                                                                                                                                                                                                        while ((read = stream.read(buffer)) != -1) {
                                                                                                                                                                                                                                                                        audio.write(buffer, 0, read);
                                                                                                                                                                                                                                                                                    }
                                                                                                                                                                                                                                                                                            } finally {
                                                                                                                                                                                                                                                                                                        stream.close();
                                                                                                                                                                                                                                                                                                                    connection.disconnect();
                                                                                                                                                                                                                                                                                                                            }

                                                                                                                                                                                                                                                                                                                                    if (status < 200 || status >= 300) {
                                                                                                                                                                                                                                                                                                                                                throw new IOException("ALMA TTS HTTP " + status);
                                                                                                                                                                                                                                                                                                                                                        }

                                                                                                                                                                                                                                                                                                                                                                byte[] received = audio.toByteArray();
        android.util.Log.i("ALMA_TTS_DIAG", "expected=" + expectedBytes + " received=" + received.length);
        return received;
                                                                                                                                                                                                                                                                                                                                                                    }
        
}
