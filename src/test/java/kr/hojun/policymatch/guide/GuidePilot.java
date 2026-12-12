package kr.hojun.policymatch.guide;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * 12/12 Gemini 파일럿 (D-039). 실제 Gemini 로 30건을 추출해 토큰 · 비용 · 실패율을 재고, 전체 1회 비용을 추정한다.
 *
 * 입력: 정답 20개 = docs/guide-gold/raw-2026-12-11.jsonl(예시 5210 제외, 정답과 같은 원문 → 12/13 채점)
 *       추가 10개 = docs/guide-pilot/raw-extra-2026-12-12.jsonl(scripts/guide-pilot-export.sh, 출처별 무작위)
 *       모집단   = docs/guide-pilot/population-2026-12-12.tsv(출처별 활성 정책 수 · 원문 평균 글자 수 → 전체 비용 추정)
 * 출력: docs/guide-pilot/{모델}.json   추출 결과(정답과 같은 키) — 12/13 채점 입력
 *       docs/guide-pilot/calls.tsv     호출 1건마다 토큰 · 시간 · 상태
 *       docs/guide-pilot/summary.txt   모델별 실패율 · 토큰 · 비용 · 전체 추정
 *
 * 운영 코드(GeminiClient · GuideInput · GuidePrompts)를 그대로 쓴다 → 잰 토큰이 12/14 전체 배치와 같은 조건이다.
 * 실행: ./gradlew guidePilot -Psmoke (1건) → ./gradlew guidePilot (전체)
 */
public final class GuidePilot {

    static final Path GOLD_RAW = Path.of("docs/guide-gold/raw-2026-12-11.jsonl");
    static final Path EXTRA_RAW = Path.of("docs/guide-pilot/raw-extra-2026-12-12.jsonl");
    static final Path POPULATION = Path.of("docs/guide-pilot/population-2026-12-12.tsv");
    static final Path OUT_DIR = Path.of("docs/guide-pilot");
    static final long EXAMPLE_ID = 5210;   // 정답 작성 예시 — 채점 대상이 아니므로 파일럿에서 뺀다

    /** 100만 토큰당 달러 [표준 입력, 표준 출력, 배치 입력, 배치 출력]. 출처: https://ai.google.dev/gemini-api/docs/pricing (2026-12-12 확인) */
    static final Map<String, double[]> PRICE = Map.of(
            "gemini-3.1-flash-lite", new double[] {0.25, 1.50, 0.125, 0.75},
            "gemini-3.5-flash-lite", new double[] {0.30, 2.50, 0.15, 1.25});

    static final int MAX_OUTPUT_TOKENS = 8192;
    static final int MAX_ATTEMPTS = 3;
    static final Set<String> KEYS = Set.of("program_name", "apply_mode", "contact", "benefit", "exclusion", "check_question",
            "documents", "form_tip", "attach_caution", "pre_submit", "result_announce", "conflict_hint");
    static final Set<String> MODES = Set.of("ONLINE", "OFFLINE", "WAIT_NOTICE", "USE_ONLY", "NONE");
    static final Set<String> TYPES = Set.of("CASH", "DISCOUNT", "SAVINGS", "LOAN", "SERVICE", "HOUSING", "JOB");
    private static final Pattern SPACES = Pattern.compile("[\\s\\u00A0\\u3000]+");

    private final ObjectMapper mapper = JsonMapper.builder().build();
    private final GuidePrompts prompts = new GuidePrompts();
    private final GeminiClient client;

    GuidePilot(String apiKey) {
        // 주소는 바꿀 일이 없다. -Dpilot.base-url 은 가짜 서버로 실행기 자체를 시험할 때만 쓴다
        String baseUrl = System.getProperty("pilot.base-url", "https://generativelanguage.googleapis.com/v1beta");
        this.client = new GeminiClient(apiKey, baseUrl, 120, mapper);
    }

    public static void main(String[] args) throws Exception {
        String key = apiKey();
        if (key.isEmpty()) {
            System.err.println("GEMINI_API_KEY 가 없습니다. 프로젝트 폴더의 .env 에 GEMINI_API_KEY=... 한 줄을 넣으세요.");
            System.exit(2);
        }
        List<String> models = Arrays.stream(System.getProperty("pilot.models", "gemini-3.1-flash-lite,gemini-3.5-flash-lite")
                .split(",")).map(String::strip).filter(m -> !m.isEmpty()).toList();
        GuidePilot pilot = new GuidePilot(key);
        if (Boolean.parseBoolean(System.getProperty("pilot.smoke", "false"))) {
            pilot.smoke(models.get(0));
        } else {
            pilot.run(models);
        }
    }

    /** 1건만 불러 키 · 결제 · 요청 형식이 맞는지 본다(약 0.1센트). */
    void smoke(String model) {
        RawSnapshot.Row row = RawSnapshot.read(GOLD_RAW, mapper).stream().filter(r -> r.id() == 5200).findFirst().orElseThrow();
        Call c = call(model, row, "gold");
        System.out.println("모델 " + model + " · 정책 5200 · 상태 " + c.status + " · 시도 " + c.attempts + "회 · " + c.elapsedMs + "ms");
        System.out.println("토큰: 입력 " + c.promptTokens + " · 출력 " + c.outputTokens + " · 생각 " + c.thoughtsTokens
                + " · 응답 모델 " + c.modelVersion);
        System.out.println(c.error != null ? "오류: " + c.error : c.text);
        if (!"OK".equals(c.status)) {
            System.exit(1);
        }
    }

    void run(List<String> models) throws IOException {
        List<Item> items = new ArrayList<>();
        RawSnapshot.read(GOLD_RAW, mapper).stream().filter(r -> r.id() != EXAMPLE_ID).forEach(r -> items.add(new Item(r, "gold")));
        if (Files.exists(EXTRA_RAW)) {
            RawSnapshot.read(EXTRA_RAW, mapper).forEach(r -> items.add(new Item(r, "extra")));
        } else {
            System.out.println("[주의] " + EXTRA_RAW + " 가 없어 정답 20개만 돌립니다 (scripts/guide-pilot-export.sh 먼저)");
        }
        Files.createDirectories(OUT_DIR);
        String runAt = OffsetDateTime.now(ZoneId.of("Asia/Seoul")).truncatedTo(ChronoUnit.SECONDS).toString();
        List<Call> all = new ArrayList<>();
        for (String model : models) {
            List<Map<String, Object>> policies = new ArrayList<>();
            String modelVersion = "";
            int i = 0;
            for (Item item : items) {
                Call c = call(model, item.row, item.set);
                all.add(c);
                modelVersion = c.modelVersion.isEmpty() ? modelVersion : c.modelVersion;
                Map<String, Object> p = new LinkedHashMap<>();
                p.put("id", item.row.id());
                p.put("set", item.set);
                p.put("source", item.row.source());
                p.put("status", c.status);
                p.put("output", c.output);
                policies.add(p);
                System.out.printf(Locale.ROOT, "[%s %2d/%d] %d %-8s %-11s 입력 %5d · 출력 %5d · 생각 %4d · %5dms%s%n", model, ++i, items.size(),
                        item.row.id(), item.row.source(), c.status, c.promptTokens, c.outputTokens, c.thoughtsTokens, c.elapsedMs,
                        c.error == null ? "" : " · " + c.error);
            }
            Map<String, Object> doc = new LinkedHashMap<>();
            doc.put("model", model);
            doc.put("model_version", modelVersion);
            doc.put("prompt_version", GuidePrompts.VERSION);
            doc.put("run_at", runAt);
            doc.put("inputs", List.of(GOLD_RAW.toString() + " (5210 제외)", EXTRA_RAW.toString()));
            doc.put("policies", policies);
            Files.writeString(OUT_DIR.resolve(model + ".json"), mapper.writeValueAsString(doc) + "\n", StandardCharsets.UTF_8);
        }
        writeCalls(all);
        String summary = summary(models, all, runAt);
        Files.writeString(OUT_DIR.resolve("summary.txt"), summary, StandardCharsets.UTF_8);
        System.out.println();
        System.out.println(summary);
    }

    /** 호출 1건: 재시도(429 · 5xx · 연결 실패만) → 형식 검사 → 근거 일치(예비). */
    Call call(String model, RawSnapshot.Row row, String set) {
        PromptKind kind = PromptKind.ofCode(row.source());
        String input = GuideInput.build(row.columns());
        GeminiRequest req = new GeminiRequest(model, prompts.systemInstruction(kind), input, prompts.schemaJson(), null, MAX_OUTPUT_TOKENS);
        Call c = new Call(model, row, set, kind, input);
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            c.attempts = attempt;
            try {
                GeminiResult r = client.generate(req);
                c.promptTokens = r.promptTokens();
                c.outputTokens = r.outputTokens();
                c.thoughtsTokens = r.thoughtsTokens();
                c.elapsedMs = r.elapsedMs();
                c.modelVersion = r.modelVersion() == null ? "" : r.modelVersion();
                c.text = r.text();
                if (!r.stopped()) {
                    c.status = "FINISH_" + r.finishReason();
                    return c;
                }
                check(c);
                return c;
            } catch (GeminiException e) {
                c.status = "API_" + e.status();
                c.error = e.getMessage();
                if (!e.retryable() || attempt == MAX_ATTEMPTS) {
                    return c;
                }
                sleep(attempt == 1 ? 5_000 : 20_000);
            }
        }
        return c;
    }

    /** 형식 검사: JSON · 12칸 · 허용 값. 12/13 검증기의 '형식' 단계와 같은 기준(그 이상은 12/13). */
    void check(Call c) {
        JsonNode out;
        try {
            out = mapper.readTree(c.text);
        } catch (RuntimeException e) {
            c.status = "FORMAT_JSON";
            return;
        }
        for (String k : KEYS) {
            if (out.path(k).isMissingNode()) {
                c.status = "FORMAT_KEY";
                c.error = "칸 없음: " + k;
                return;
            }
        }
        List<String> bad = new ArrayList<>();
        strings(out.path("apply_mode").path("values")).stream().filter(v -> !MODES.contains(v)).forEach(bad::add);
        strings(out.path("benefit").path("types")).stream().filter(v -> !TYPES.contains(v)).forEach(bad::add);
        JsonNode q = out.path("check_question");
        for (int i = 0; i < q.size(); i++) {
            String pass = RawSnapshot.text(q.get(i).path("pass"), mapper);
            if (!"예".equals(pass) && !"아니오".equals(pass)) {
                bad.add("pass=" + pass);
            }
        }
        if (!bad.isEmpty()) {
            c.status = "FORMAT_ENUM";
            c.error = "허용 값 아님: " + bad;
            return;
        }
        c.status = "OK";
        c.output = out;
        countEvidence(c, out);
    }

    /** 근거 일치(예비 지표): 근거가 AI 입력 글 안에 그대로 있는가(공백 무시). 정식 검사는 12/13 검증기. */
    void countEvidence(Call c, JsonNode out) {
        String hay = squeeze(c.input);
        List<JsonNode> evs = new ArrayList<>();
        for (String k : KEYS) {
            JsonNode node = out.path(k);
            if (node.isArray()) {
                for (int i = 0; i < node.size(); i++) {
                    evs.add(node.get(i).path("evidence"));
                }
            } else {
                evs.add(node.path("evidence"));
            }
        }
        for (JsonNode ev : evs) {
            for (String e : strings(ev)) {
                if (squeeze(e).isEmpty()) {
                    continue;
                }
                c.evidenceTotal++;
                if (hay.contains(squeeze(e))) {
                    c.evidenceFound++;
                }
            }
        }
    }

    void writeCalls(List<Call> calls) throws IOException {
        StringBuilder sb = new StringBuilder("model\tid\tset\tsource\tkind\tinput_chars\traw_chars\tprompt_tokens\toutput_tokens\t"
                + "thoughts_tokens\tstatus\tattempts\telapsed_ms\tevidence_total\tevidence_found\n");
        for (Call c : calls) {
            sb.append(String.join("\t", c.model, String.valueOf(c.row.id()), c.set, c.row.source(), c.kind.name(),
                    String.valueOf(GuideText.length(c.input)), String.valueOf(rawChars(c.row)), String.valueOf(c.promptTokens),
                    String.valueOf(c.outputTokens), String.valueOf(c.thoughtsTokens), c.status, String.valueOf(c.attempts),
                    String.valueOf(c.elapsedMs), String.valueOf(c.evidenceTotal), String.valueOf(c.evidenceFound))).append('\n');
        }
        Files.writeString(OUT_DIR.resolve("calls.tsv"), sb.toString(), StandardCharsets.UTF_8);
    }

    String summary(List<String> models, List<Call> all, String runAt) throws IOException {
        Map<String, double[]> population = readPopulation();
        StringBuilder s = new StringBuilder();
        s.append("Gemini 파일럿 ").append(runAt).append(" · 프롬프트 ").append(GuidePrompts.VERSION).append('\n');
        for (String model : models) {
            List<Call> calls = all.stream().filter(c -> c.model.equals(model)).toList();
            List<Call> ok = calls.stream().filter(c -> "OK".equals(c.status)).toList();
            s.append("\n== ").append(model).append(" ==\n");
            Map<String, Long> byStatus = calls.stream().collect(Collectors.groupingBy(c -> c.status, TreeMap::new, Collectors.counting()));
            s.append(String.format(Locale.ROOT, "호출 %d건 · 성공 %d · 실패율 %.1f%% · 상태 %s · 재시도 포함 호출 %d건%n",
                    calls.size(), ok.size(), pct(calls.size() - ok.size(), calls.size()), byStatus,
                    calls.stream().filter(c -> c.attempts > 1).count()));
            long[] ms = calls.stream().mapToLong(c -> c.elapsedMs).sorted().toArray();
            if (ms.length > 0) {
                s.append(String.format(Locale.ROOT, "응답 시간 중앙값 %dms · 최대 %dms%n", ms[ms.length / 2], ms[ms.length - 1]));
            }
            int evT = ok.stream().mapToInt(c -> c.evidenceTotal).sum();
            int evF = ok.stream().mapToInt(c -> c.evidenceFound).sum();
            s.append(String.format(Locale.ROOT, "근거 일치(예비, 공백 무시 포함 검사) %d/%d = %.1f%%%n", evF, evT, pct(evF, evT)));

            s.append("출처별 평균 토큰 (입력 · 출력 · 생각 · 원문 글자):\n");
            Map<String, List<Call>> bySource = calls.stream().filter(c -> c.promptTokens > 0)
                    .collect(Collectors.groupingBy(c -> c.row.source(), TreeMap::new, Collectors.toList()));
            bySource.forEach((src, cs) -> s.append(String.format(Locale.ROOT, "  %-9s %2d건 · 입력 %6.0f · 출력 %5.0f · 생각 %4.0f · 원문 %5.0f자%n",
                    src, cs.size(), avg(cs, c -> c.promptTokens), avg(cs, c -> c.outputTokens), avg(cs, c -> c.thoughtsTokens),
                    avg(cs, c -> rawChars(c.row)))));

            double[] price = PRICE.get(model);
            long in = calls.stream().mapToLong(c -> c.promptTokens).sum();
            long out = calls.stream().mapToLong(c -> c.outputTokens + c.thoughtsTokens).sum();
            if (price == null) {
                s.append("가격표 없음 — PRICE 에 추가 후 다시 계산\n");
                continue;
            }
            s.append(String.format(Locale.ROOT, "이번 %d건 비용: 입력 %,d · 출력(생각 포함) %,d 토큰 → 표준 $%.4f (배치였다면 $%.4f)%n",
                    calls.size(), in, out, cost(in, out, price[0], price[1]), cost(in, out, price[2], price[3])));

            if (population.isEmpty()) {
                s.append("전체 추정: ").append(POPULATION).append(" 가 없어 생략\n");
                continue;
            }
            // 전체 추정: 프롬프트 종류별로 '입력 토큰 = 고정분(시스템 지시문 · 스키마) + 원문 1자당 토큰 × 원문 글자'를 맞춘 뒤 모집단에 적용
            double[] global = fit(calls.stream().filter(c -> c.promptTokens > 0).toList(), null);
            Map<PromptKind, double[]> fit = new TreeMap<>();
            for (PromptKind kind : PromptKind.values()) {
                List<Call> ks = calls.stream().filter(c -> c.kind == kind && c.promptTokens > 0).toList();
                if (!ks.isEmpty()) {
                    fit.put(kind, fit(ks, global));
                }
            }
            double totalIn = 0;
            double totalOut = 0;
            long totalN = 0;
            s.append("전체 1회 추정 (출처 · 정책 수 · 원문 평균 글자 → 입력 · 출력 토큰):\n");
            for (Map.Entry<String, double[]> e : population.entrySet()) {
                PromptKind kind = PromptKind.ofCode(e.getKey());
                double n = e.getValue()[0];
                double chars = e.getValue()[1];
                double[] f = fit.get(kind);
                List<Call> srcCalls = bySource.getOrDefault(e.getKey(), List.of());
                if (f == null || srcCalls.isEmpty()) {
                    s.append("  ").append(e.getKey()).append(": 표본 없음 — 추정에서 빠짐\n");
                    continue;
                }
                double inPer = f[0] + f[1] * chars;
                double outPer = avg(srcCalls, c -> c.outputTokens + c.thoughtsTokens);
                totalIn += n * inPer;
                totalOut += n * outPer;
                totalN += (long) n;
                s.append(String.format(Locale.ROOT, "  %-9s %,6.0f건 · %,5.0f자 → 건당 입력 %,6.0f · 출력 %,5.0f (고정 %,.0f + 1자당 %.3f)%n",
                        e.getKey(), n, chars, inPer, outPer, f[0], f[1]));
            }
            s.append(String.format(Locale.ROOT, "  합계 %,d건 · 입력 %,.0f · 출력 %,.0f 토큰%n", totalN, totalIn, totalOut));
            s.append(String.format(Locale.ROOT, "  → 1회 표준 $%.2f · 배치 $%.2f · 이중 추출 상한(×2) 배치 $%.2f%n",
                    cost(totalIn, totalOut, price[0], price[1]), cost(totalIn, totalOut, price[2], price[3]),
                    2 * cost(totalIn, totalOut, price[2], price[3])));
        }
        return s.toString();
    }

    /**
     * 최소제곱 직선: 입력 토큰 = a(고정분: 시스템 지시문 · 스키마) + b(원문 1자당 토큰) × 원문 글자.
     * 표본 3개 미만이거나 기울기가 0 이하이면 전체 표본의 기울기(global)를 빌려 고정분만 이 종류에서 구한다.
     * global 도 없으면(전체 직선을 구하는 중) 평균 비율(a = 0)로 둔다.
     */
    static double[] fit(List<Call> cs, double[] global) {
        double n = cs.size();
        double mx = cs.stream().mapToDouble(c -> rawChars(c.row)).average().orElse(0);
        double my = cs.stream().mapToDouble(c -> c.promptTokens).average().orElse(0);
        double sxx = cs.stream().mapToDouble(c -> Math.pow(rawChars(c.row) - mx, 2)).sum();
        double sxy = cs.stream().mapToDouble(c -> (rawChars(c.row) - mx) * (c.promptTokens - my)).sum();
        if (n >= 3 && sxx > 0 && sxy > 0) {
            double b = sxy / sxx;
            return new double[] {my - b * mx, b};
        }
        if (global != null) {
            return new double[] {my - global[1] * mx, global[1]};
        }
        return new double[] {0, mx == 0 ? 0 : my / mx};
    }

    /** 모집단 원문 글자 수와 같은 기준: 보내는 칸의 원문 글자 합(정규화 전, SQL CHAR_LENGTH 와 같음). */
    static int rawChars(RawSnapshot.Row row) {
        int sum = 0;
        for (GuideInput.Field f : GuideInput.FIELDS) {
            String v = row.columns().get(f.column());
            sum += v == null ? 0 : v.codePointCount(0, v.length());
        }
        return sum;
    }

    /** source \t n \t avg_raw_chars (scripts/guide-pilot-export.sh 의 두 번째 결과). */
    Map<String, double[]> readPopulation() throws IOException {
        Map<String, double[]> out = new TreeMap<>();
        if (!Files.exists(POPULATION)) {
            return out;
        }
        for (String line : Files.readAllLines(POPULATION, StandardCharsets.UTF_8)) {
            String[] f = line.split("\t");
            if (f.length >= 3 && f[1].matches("\\d+")) {
                out.put(f[0], new double[] {Double.parseDouble(f[1]), Double.parseDouble(f[2])});
            }
        }
        return out;
    }

    private List<String> strings(JsonNode array) {
        List<String> out = new ArrayList<>();
        if (array.isArray()) {
            for (int i = 0; i < array.size(); i++) {
                String t = RawSnapshot.text(array.get(i), mapper);
                if (t != null) {
                    out.add(t);
                }
            }
        }
        return out;
    }

    private static String squeeze(String text) {
        return SPACES.matcher(GuideText.normalize(text)).replaceAll("");
    }

    private static double avg(List<Call> cs, java.util.function.ToDoubleFunction<Call> f) {
        return cs.stream().mapToDouble(f).average().orElse(0);
    }

    private static double cost(double in, double out, double inPrice, double outPrice) {
        return (in * inPrice + out * outPrice) / 1_000_000;
    }

    private static double pct(long part, long whole) {
        return whole == 0 ? 0 : 100.0 * part / whole;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** 키: 환경 변수 GEMINI_API_KEY → 없으면 프로젝트 폴더 .env 의 GEMINI_API_KEY= 줄. */
    static String apiKey() {
        String env = System.getenv("GEMINI_API_KEY");
        if (env != null && !env.isBlank()) {
            return env.strip();
        }
        Path dotenv = Path.of(".env");
        if (!Files.exists(dotenv)) {
            return "";
        }
        try {
            for (String line : Files.readAllLines(dotenv, StandardCharsets.UTF_8)) {
                if (line.startsWith("GEMINI_API_KEY=")) {
                    return line.substring("GEMINI_API_KEY=".length()).strip();
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return "";
    }

    record Item(RawSnapshot.Row row, String set) {
    }

    /** 호출 1건의 기록. */
    static final class Call {
        final String model;
        final RawSnapshot.Row row;
        final String set;
        final PromptKind kind;
        final String input;
        String status = "NOT_RUN";
        String error;
        String text = "";
        String modelVersion = "";
        Object output;
        int attempts;
        int promptTokens;
        int outputTokens;
        int thoughtsTokens;
        long elapsedMs;
        int evidenceTotal;
        int evidenceFound;

        Call(String model, RawSnapshot.Row row, String set, PromptKind kind, String input) {
            this.model = model;
            this.row = row;
            this.set = set;
            this.kind = kind;
            this.input = input;
        }
    }
}
