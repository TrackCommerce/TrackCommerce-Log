package school.sptech.service;

// Jackson (jackson-databind): JsonNode é a árvore do JSON; ObjectMapper lê o arquivo Gold.
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;

// AWS SDK v2: SdkException é a exceção-base de qualquer falha do SDK (sem credenciais, sem rede, objeto inexistente...); S3Client lê o objeto; GetObjectRequest descreve qual objeto baixar.
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.S3Object;

// java.io / java.nio.file: File lista pastas/arquivos locais; Files/Path leem o conteúdo; IOException é a exceção de I/O.
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

// java.time: LocalDateTime = data e hora; DateTimeFormatter define o formato do texto; DateTimeParseException é lançada quando o texto não está nesse formato.
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

// java.util: ArrayList/List/LinkedHashMap guardam coleções de objetos em memória.
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Stream;

// Projeto: cliente S3, configuração, modelos e utilitário.
import school.sptech.cliente.S3Provider;
import school.sptech.config.Config;
import school.sptech.model.Fonte;
import school.sptech.model.MaquinaGold;
import school.sptech.model.Ponto;
import school.sptech.util.Formatador;

/**
 * Lê o JSON Gold gerado pelo ETL (S3 ou pasta local) e extrai a série histórica de uma métrica.
 *
 * Ordem de leitura: se o S3 estiver ativo, tenta o bucket primeiro; se falhar (ou se estiver
 * desativado), lê da pasta local (GOLD_DIR_LOCAL). Assim o programa roda sem o S3.
 *
 * O Gold é lido como árvore JSON (JsonNode) e não como DTO porque o formato é grande e dinâmico:
 * só precisamos de alguns campos de "historico" de cada seção (cpu, ram, disco, rede).
 */
public class GoldReader {

    // ==================================================================
    // ATRIBUTOS
    // ==================================================================

    // Formato do campo "timestamp" do Gold (o mesmo FORMATO_TIMESTAMP do ETL).
    private static final DateTimeFormatter FORMATO = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    // Configuração (bucket, prefixo e pasta local do Gold).
    private final Config config;

    // Cliente S3; fica null quando o S3 está desativado.
    private final S3Client s3Client;

    // Converte os bytes do arquivo em JsonNode.
    private final ObjectMapper objectMapper;

    // ==================================================================
    // CONSTRUTORES
    // ==================================================================

    /** Só cria o cliente S3 quando o S3 está ativo (bucket informado e modo offline desligado). */
    public GoldReader(Config config) {
        this.config = config;
        this.objectMapper = new ObjectMapper();

        if (config.s3Ativo()) {
            this.s3Client = new S3Provider(config).getS3Client();
        } else {
            this.s3Client = null;
            System.out.println("[INFO] S3 desativado: o Gold será lido da pasta local " + config.getGoldDirLocal());
        }
    }

    // ==================================================================
    // MÉTODOS
    // ==================================================================

    /** Mesma normalização do ETL: minúsculas e sem "-" nem "_" (feita caractere a caractere). */
    public static String normalizar(String id) {
        if (id == null) {
            return "";
        }
        StringBuilder resultado = new StringBuilder();
        for (Integer i = 0; i < id.length(); i++) {
            Character c = id.charAt(i);
            if (c == '-' || c == '_') {
                continue; // descarta hífen e sublinhado
            }
            if (c >= 'A' && c <= 'Z') {
                c = (char) (c + 32); // letra maiúscula ASCII -> minúscula (diferença de 32 na tabela ASCII)
            } else if (c > 127) {
                c = Character.toLowerCase(c); // letras fora do ASCII (acentos): a conta de +32 não vale
            }
            resultado.append(c);
        }
        return resultado.toString();
    }

    /** Mesma regra do nome_seguro() do ETL: só letras, números, "-" e "_"; o resto vira "_" (máx. 120 caracteres). */
    public static String nomeSeguro(String texto) {
        StringBuilder resultado = new StringBuilder();
        for (Integer i = 0; i < texto.length(); i++) {
            if (resultado.length() >= 120) {
                break; // o ETL corta o nome em 120 caracteres
            }
            Character c = texto.charAt(i);
            // Character.isLetterOrDigit é usado porque o ETL (isalnum do Python) também aceita letras acentuadas.
            if (Character.isLetterOrDigit(c) || c == '-' || c == '_') {
                resultado.append(c);
            } else {
                resultado.append('_');
            }
        }
        return resultado.toString();
    }

    /**
     * Prioridade:
     *  1) JSON Gold no formato novo do ETL (<empresa>/<id>/atual.json -> historico/<data_referencia>.json ou dashboard.json);
     *  2) JSON Gold legado (<empresa>/<id>_sistema.json);
     *  3) CSV Silver legado (<empresa>/<id>_sistema.csv).
     * Não faz fallback em erros de autenticação/permissão do S3, evitando analisar dados desatualizados.
     */
    public JsonNode ler(String empresaId, String identificador) throws IOException {
        return ler(empresaId, identificador, false);
    }

    public JsonNode ler(String empresaId, String identificador, boolean incluirHistoricoCompleto) throws IOException {
        String pasta = nomeSeguro(empresaId);
        String idNorm = nomeSeguro(normalizar(identificador));
        String base = idNorm + "_sistema";
        String prefixoGold = Config.normalizarPrefixo(config.getGoldPrefix());
        String chaveJsonLegadoPrefixo = prefixoGold.isEmpty()
                ? pasta + "/" + base + ".json"
                : prefixoGold + "/" + pasta + "/" + base + ".json";
        String chaveJsonLegadoRaiz = pasta + "/" + base + ".json";
        String prefixoSilver = Config.normalizarPrefixo(
                System.getenv().getOrDefault("SILVER_PREFIX", "track-commerce/silver"));
        String chaveCsv = prefixoSilver.isEmpty()
                ? pasta + "/" + base + ".csv"
                : prefixoSilver + "/" + pasta + "/" + base + ".csv";

        if (s3Client != null) {
            JsonNode goldNovo = lerGoldEstruturadoS3(pasta, idNorm, prefixoGold, incluirHistoricoCompleto);
            if (goldNovo != null) {
                return goldNovo;
            }
            byte[] json = baixarSeExistir(chaveJsonLegadoPrefixo);
            if (json != null) {
                System.out.println("[METRICAS] JSON Gold: " + chaveJsonLegadoPrefixo);
                return objectMapper.readTree(json);
            }
            if (!chaveJsonLegadoRaiz.equals(chaveJsonLegadoPrefixo)) {
                json = baixarSeExistir(chaveJsonLegadoRaiz);
                if (json != null) {
                    System.out.println("[METRICAS] JSON Gold: " + chaveJsonLegadoRaiz);
                    return objectMapper.readTree(json);
                }
            }
            byte[] csv = baixarSeExistir(chaveCsv);
            if (csv != null) {
                System.out.println("[METRICAS] CSV Silver: " + chaveCsv);
                return csvParaGold(new String(csv, StandardCharsets.UTF_8));
            }
            throw new IOException("Nenhum JSON Gold ou CSV Silver no S3 para " + pasta + "/" + idNorm);
        }

        JsonNode goldNovoLocal = lerGoldEstruturadoLocal(pasta, idNorm, incluirHistoricoCompleto);
        if (goldNovoLocal != null) {
            return goldNovoLocal;
        }
        Path gold = Path.of(config.getGoldDirLocal(), pasta, base + ".json");
        if (Files.isRegularFile(gold)) {
            System.out.println("[METRICAS] JSON local: " + gold);
            return objectMapper.readTree(Files.readAllBytes(gold));
        }
        Path goldRaiz = Path.of(config.getGoldDirLocal(), base + ".json");
        if (Files.isRegularFile(goldRaiz)) {
            System.out.println("[METRICAS] JSON local: " + goldRaiz);
            return objectMapper.readTree(Files.readAllBytes(goldRaiz));
        }
        String dirSilver = obterDirSilverLocal();
        Path silver = Path.of(dirSilver, pasta, base + ".csv");
        if (Files.isRegularFile(silver)) {
            System.out.println("[METRICAS] CSV local: " + silver);
            return csvParaGold(Files.readString(silver, StandardCharsets.UTF_8));
        }
        Path silverRaiz = Path.of(dirSilver, base + ".csv");
        if (Files.isRegularFile(silverRaiz)) {
            System.out.println("[METRICAS] CSV local: " + silverRaiz);
            return csvParaGold(Files.readString(silverRaiz, StandardCharsets.UTF_8));
        }
        throw new IOException("Sem JSON Gold ou CSV Silver local para " + identificador);
    }

    /**
     * Lê o formato estruturado do ETL novo no S3:
     *   <empresa>/<id>/atual.json -> resolve data_referencia -> <empresa>/<id>/historico/<YYYY-MM-DD>.json
     * (tenta na raiz do bucket e também sob GOLD_PREFIX, com fallback para dashboard.json / atual.json).
     */
    private JsonNode lerGoldEstruturadoS3(String pasta, String idNorm, String prefixoGold,
                                          boolean incluirHistoricoCompleto) throws IOException {
        List<String> bases = new ArrayList<>();
        bases.add(pasta + "/" + idNorm);
        if (!prefixoGold.isEmpty()) {
            bases.add(prefixoGold + "/" + pasta + "/" + idNorm);
        }

        for (String baseDir : bases) {
            String chaveAtual = baseDir + "/atual.json";
            byte[] bytesAtual = baixarSeExistir(chaveAtual);
            JsonNode atualNode = bytesAtual != null ? objectMapper.readTree(bytesAtual) : null;

            if (incluirHistoricoCompleto) {
                List<String> chavesHist = listarChavesHistoricoS3(baseDir + "/historico/");
                if (!chavesHist.isEmpty()) {
                    List<JsonNode> docsHist = new ArrayList<>();
                    for (String chaveHist : chavesHist) {
                        byte[] bytesHist = baixarSeExistir(chaveHist);
                        if (bytesHist != null) {
                            docsHist.add(objectMapper.readTree(bytesHist));
                        }
                    }
                    if (!docsHist.isEmpty()) {
                        System.out.println("[METRICAS] JSON Gold (historico completo: "
                                + docsHist.size() + " arquivo(s) em " + baseDir + "/historico/)");
                        return mesclarHistoricosGold(atualNode, docsHist);
                    }
                }
            }

            String dataRef = extrairDataReferencia(atualNode);
            if (!Formatador.textoVazio(dataRef)) {
                String chaveHist = baseDir + "/historico/" + dataRef + ".json";
                byte[] bytesHist = baixarSeExistir(chaveHist);
                if (bytesHist != null) {
                    System.out.println("[METRICAS] JSON Gold (historico): " + chaveHist);
                    return objectMapper.readTree(bytesHist);
                }
            }

            String chaveDash = baseDir + "/dashboard.json";
            byte[] bytesDash = baixarSeExistir(chaveDash);
            if (bytesDash != null) {
                System.out.println("[METRICAS] JSON Gold (dashboard): " + chaveDash);
                return garantirHistoricoNoGold(objectMapper.readTree(bytesDash));
            }

            if (atualNode != null) {
                System.out.println("[METRICAS] JSON Gold (atual): " + chaveAtual);
                return garantirHistoricoNoGold(atualNode);
            }
        }
        return null;
    }

    /** Lê o formato estruturado do ETL novo na pasta local (<goldDirLocal>/<empresa>/<id>/...). */
    private JsonNode lerGoldEstruturadoLocal(String pasta, String idNorm, boolean incluirHistoricoCompleto) throws IOException {
        Path pastaInst = Path.of(config.getGoldDirLocal(), pasta, idNorm);
        if (!Files.isDirectory(pastaInst)) {
            return null;
        }
        Path arqAtual = pastaInst.resolve("atual.json");
        JsonNode atualNode = Files.isRegularFile(arqAtual)
                ? objectMapper.readTree(Files.readAllBytes(arqAtual))
                : null;

        if (incluirHistoricoCompleto) {
            Path pastaHist = pastaInst.resolve("historico");
            if (Files.isDirectory(pastaHist)) {
                List<Path> arquivosHist = new ArrayList<>();
                try (Stream<Path> stream = Files.list(pastaHist)) {
                    stream.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".json"))
                            .sorted()
                            .forEach(arquivosHist::add);
                }
                if (!arquivosHist.isEmpty()) {
                    List<JsonNode> docsHist = new ArrayList<>();
                    for (Path arqHist : arquivosHist) {
                        docsHist.add(objectMapper.readTree(Files.readAllBytes(arqHist)));
                    }
                    System.out.println("[METRICAS] JSON local (historico completo: "
                            + docsHist.size() + " arquivo(s) em " + pastaHist + ")");
                    return mesclarHistoricosGold(atualNode, docsHist);
                }
            }
        }

        String dataRef = extrairDataReferencia(atualNode);
        if (!Formatador.textoVazio(dataRef)) {
            Path arqHist = pastaInst.resolve("historico").resolve(dataRef + ".json");
            if (Files.isRegularFile(arqHist)) {
                System.out.println("[METRICAS] JSON local (historico): " + arqHist);
                return objectMapper.readTree(Files.readAllBytes(arqHist));
            }
        }

        Path arqDash = pastaInst.resolve("dashboard.json");
        if (Files.isRegularFile(arqDash)) {
            System.out.println("[METRICAS] JSON local (dashboard): " + arqDash);
            return garantirHistoricoNoGold(objectMapper.readTree(Files.readAllBytes(arqDash)));
        }

        if (atualNode != null) {
            System.out.println("[METRICAS] JSON local (atual): " + arqAtual);
            return garantirHistoricoNoGold(atualNode);
        }
        return null;
    }

    private List<String> listarChavesHistoricoS3(String prefixoHistorico) throws IOException {
        List<String> chaves = new ArrayList<>();
        try {
            String token = null;
            do {
                ListObjectsV2Request.Builder req = ListObjectsV2Request.builder()
                        .bucket(config.getAwsBucket())
                        .prefix(prefixoHistorico);
                if (token != null) {
                    req.continuationToken(token);
                }
                ListObjectsV2Response resp = s3Client.listObjectsV2(req.build());
                for (S3Object obj : resp.contents()) {
                    String k = obj.key();
                    if (k != null && k.endsWith(".json")) {
                        chaves.add(k);
                    }
                }
                token = Boolean.TRUE.equals(resp.isTruncated()) ? resp.nextContinuationToken() : null;
            } while (token != null);
        } catch (SdkException e) {
            throw new IOException("Falha S3 ao listar " + prefixoHistorico + ": " + e.getMessage(), e);
        }
        Collections.sort(chaves);
        return chaves;
    }

    private JsonNode mesclarHistoricosGold(JsonNode atualNode, List<JsonNode> docsHist) {
        JsonNode baseNode = atualNode != null ? atualNode : docsHist.get(docsHist.size() - 1);
        ObjectNode combinado = baseNode instanceof ObjectNode
                ? ((ObjectNode) baseNode).deepCopy()
                : objectMapper.createObjectNode();

        String[] secoes = {"cpu", "ram", "swap", "disco", "rede"};
        for (String secao : secoes) {
            ObjectNode secObj = objectMapper.createObjectNode();
            ArrayNode arr = secObj.putArray("historico");
            for (JsonNode doc : docsHist) {
                JsonNode histNode = doc.path(secao).path("historico");
                if (histNode.isArray()) {
                    for (JsonNode ponto : histNode) {
                        arr.add(ponto.deepCopy());
                    }
                }
            }
            combinado.set(secao, secObj);
        }

        if (combinado.path("maquina").isMissingNode() || combinado.path("maquina").isNull()) {
            JsonNode ultimaMaq = docsHist.get(docsHist.size() - 1).path("maquina");
            if (!ultimaMaq.isMissingNode()) {
                combinado.set("maquina", ultimaMaq.deepCopy());
            }
        }
        return combinado;
    }

    private String extrairDataReferencia(JsonNode node) {
        if (node == null) {
            return null;
        }
        String dataRef = textoOuNulo(node.path("maquina").path("data_referencia"));
        if (!Formatador.textoVazio(dataRef)) {
            return dataRef.trim();
        }
        String ultimo = textoOuNulo(node.path("maquina").path("ultimo_registro"));
        if (!Formatador.textoVazio(ultimo) && ultimo.trim().length() >= 10) {
            return ultimo.trim().substring(0, 10);
        }
        return null;
    }

    /**
     * Quando o Gold carregado é dashboard.json ou atual.json (sem array cpu.historico),
     * sintetiza um ponto em historico a partir do snapshot atual (e/ou janelas_15m)
     * para manter avaliação de alertas e detecção de POSSIVEL_DOWNTIME funcionais.
     */
    private JsonNode garantirHistoricoNoGold(JsonNode node) {
        if (!(node instanceof ObjectNode raiz)) {
            return node;
        }
        if (raiz.path("cpu").path("historico").isArray() && raiz.path("cpu").path("historico").size() > 0) {
            return raiz;
        }

        String tsUltimo = textoOuNulo(raiz.path("maquina").path("ultimo_registro"));
        JsonNode hist15m = raiz.path("janelas_15m").path("historico_15m");

        if (hist15m.isArray() && hist15m.size() > 0) {
            ArrayNode cpuHist = obterOuCriarHistorico(raiz, "cpu");
            ArrayNode ramHist = obterOuCriarHistorico(raiz, "ram");
            ArrayNode swapHist = obterOuCriarHistorico(raiz, "swap");
            ArrayNode discoHist = obterOuCriarHistorico(raiz, "disco");
            ArrayNode redeHist = obterOuCriarHistorico(raiz, "rede");

            for (JsonNode reg : hist15m) {
                String ts = textoOuNulo(reg.path("timestamp"));
                if (Formatador.textoVazio(ts)) continue;
                ObjectNode cPonto = cpuHist.addObject().put("timestamp", ts);
                copiarSeNumero(cPonto, "cpu_percent", reg.path("cpu_percent"));
                copiarSeNumero(cPonto, "load_1m", reg.path("load_1m"));
                copiarSeNumero(cPonto, "cpu_iowait_pct", reg.path("cpu_iowait_pct"));

                adicionarPontoSeNumero(ramHist, ts, "ram_percent", reg.path("ram_percent"));

                ObjectNode sPonto = swapHist.addObject().put("timestamp", ts);
                copiarSeNumero(sPonto, "swap_percent", reg.path("swap_percent"));
                copiarSeNumero(sPonto, "swap_sout_mb_s", reg.path("swap_sout_mb_s"));

                ObjectNode dPonto = discoHist.addObject().put("timestamp", ts);
                copiarSeNumero(dPonto, "disco_percent", reg.path("disco_percent"));
                copiarSeNumero(dPonto, "disco_latencia_ms", reg.path("disco_latencia_ms"));
                copiarSeNumero(dPonto, "disco_iops_total", reg.path("disco_iops_total"));
                if (reg.path("disco_leitura_mb_s").isNumber()) {
                    dPonto.put("disco_leitura_mb_s", reg.path("disco_leitura_mb_s").asDouble());
                    dPonto.put("disco_leitura_bytes_s", reg.path("disco_leitura_mb_s").asDouble() * 1_000_000.0);
                }
                if (reg.path("disco_escrita_mb_s").isNumber()) {
                    dPonto.put("disco_escrita_mb_s", reg.path("disco_escrita_mb_s").asDouble());
                    dPonto.put("disco_escrita_bytes_s", reg.path("disco_escrita_mb_s").asDouble() * 1_000_000.0);
                }

                ObjectNode rPonto = redeHist.addObject().put("timestamp", ts);
                copiarSeNumero(rPonto, "rede_download_mb_m", reg.path("rede_download_mb_m"));
                copiarSeNumero(rPonto, "rede_upload_mb_m", reg.path("rede_upload_mb_m"));
                copiarSeNumero(rPonto, "globalping_latencia_ms", reg.path("globalping_latencia_ms"));
                copiarSeNumero(rPonto, "globalping_perda_pacotes", reg.path("globalping_perda_pacotes"));
                copiarSeNumero(rPonto, "rede_established_pct", reg.path("rede_established_pct"));
                copiarSeNumero(rPonto, "rede_perda_pacotes_local", reg.path("rede_perda_pacotes_local"));
                copiarSeNumero(rPonto, "rede_download_mil_pacotes_m", reg.path("rede_download_mil_pacotes_m"));
                copiarSeNumero(rPonto, "rede_upload_mil_pacotes_m", reg.path("rede_upload_mil_pacotes_m"));
                if (reg.path("rede_download_mb_m").isNumber()) {
                    rPonto.put("rede_download_bytes_s", (reg.path("rede_download_mb_m").asDouble() * 1_048_576.0) / 60.0);
                }
                if (reg.path("rede_upload_mb_m").isNumber()) {
                    rPonto.put("rede_upload_bytes_s", (reg.path("rede_upload_mb_m").asDouble() * 1_048_576.0) / 60.0);
                }
            }
            return raiz;
        }

        if (!Formatador.textoVazio(tsUltimo)) {
            ObjectNode cpuPonto = obterOuCriarHistorico(raiz, "cpu").addObject().put("timestamp", tsUltimo);
            copiarSeNumero(cpuPonto, "cpu_percent", raiz.path("cpu").path("atual").path("uso_percent"));
            copiarSeNumero(cpuPonto, "load_1m", raiz.path("cpu").path("atual").path("load_average").path("1m"));
            copiarSeNumero(cpuPonto, "cpu_iowait_pct", raiz.path("cpu").path("atual").path("modos_percent").path("iowait"));

            adicionarPontoSeNumero(obterOuCriarHistorico(raiz, "ram"), tsUltimo, "ram_percent", raiz.path("ram").path("atual").path("uso_percent"));

            ObjectNode swapPonto = obterOuCriarHistorico(raiz, "swap").addObject().put("timestamp", tsUltimo);
            copiarSeNumero(swapPonto, "swap_percent", raiz.path("swap").path("atual").path("uso_percent"));
            copiarSeNumero(swapPonto, "swap_sout_mb_s", raiz.path("swap").path("atual").path("sout_mb_s"));

            ObjectNode discoPonto = obterOuCriarHistorico(raiz, "disco").addObject().put("timestamp", tsUltimo);
            copiarSeNumero(discoPonto, "disco_percent", raiz.path("disco").path("atual").path("uso_percent"));
            copiarSeNumero(discoPonto, "disco_leitura_bytes_s", raiz.path("disco").path("atual").path("leitura_bytes_s"));
            copiarSeNumero(discoPonto, "disco_escrita_bytes_s", raiz.path("disco").path("atual").path("escrita_bytes_s"));
            copiarSeNumero(discoPonto, "disco_latencia_ms", raiz.path("disco").path("atual").path("latencia_ms").path("media"));
            copiarSeNumero(discoPonto, "disco_iops_total", raiz.path("disco").path("atual").path("iops").path("total"));

            ObjectNode redePonto = obterOuCriarHistorico(raiz, "rede").addObject().put("timestamp", tsUltimo);
            copiarSeNumero(redePonto, "rede_download_bytes_s", raiz.path("rede").path("atual").path("download_bytes_s"));
            copiarSeNumero(redePonto, "rede_upload_bytes_s", raiz.path("rede").path("atual").path("upload_bytes_s"));
            copiarSeNumero(redePonto, "rede_download_mb_m", raiz.path("rede").path("atual").path("volume_download_mb_m"));
            copiarSeNumero(redePonto, "rede_upload_mb_m", raiz.path("rede").path("atual").path("volume_upload_mb_m"));
            copiarSeNumero(redePonto, "rede_established_pct", raiz.path("rede").path("atual").path("conexoes").path("established_pct"));
            copiarSeNumero(redePonto, "rede_perda_pacotes_local", raiz.path("rede").path("atual").path("perda_pacotes_local"));
            copiarSeNumero(redePonto, "rede_download_mil_pacotes_m", raiz.path("rede").path("atual").path("pacotes_download_mil_m"));
            copiarSeNumero(redePonto, "rede_upload_mil_pacotes_m", raiz.path("rede").path("atual").path("pacotes_upload_mil_m"));
            copiarSeNumero(redePonto, "globalping_latencia_ms", raiz.path("rede").path("globalping").path("latencia_externa_ms"));
            copiarSeNumero(redePonto, "globalping_perda_pacotes", raiz.path("rede").path("globalping").path("perda_externa_pacotes"));
        }
        return raiz;
    }

    private ArrayNode obterOuCriarHistorico(ObjectNode raiz, String secao) {
        JsonNode secNode = raiz.get(secao);
        ObjectNode secObj = (secNode instanceof ObjectNode) ? (ObjectNode) secNode : raiz.putObject(secao);
        JsonNode hist = secObj.get("historico");
        return (hist instanceof ArrayNode) ? (ArrayNode) hist : secObj.putArray("historico");
    }

    private void adicionarPontoSeNumero(ArrayNode destino, String ts, String campo, JsonNode valor) {
        if (valor != null && valor.isNumber()) {
            destino.addObject().put("timestamp", ts).put(campo, valor.asDouble());
        }
    }

    private void copiarSeNumero(ObjectNode destino, String campo, JsonNode valor) {
        if (valor != null && valor.isNumber()) {
            destino.put(campo, valor.asDouble());
        }
    }

    private String obterDirSilverLocal() {
        if (!Formatador.textoVazio(config.getSilverDirLocal())) {
            return config.getSilverDirLocal();
        }
        return Path.of(config.getGoldDirLocal()).resolveSibling("silver").toString();
    }

    private byte[] baixarSeExistir(String chave) throws IOException {
        try {
            return s3Client.getObjectAsBytes(GetObjectRequest.builder()
                    .bucket(config.getAwsBucket()).key(chave).build()).asByteArray();
        } catch (NoSuchKeyException e) {
            return null;
        } catch (SdkException e) {
            throw new IOException("Falha S3 ao ler " + chave + ": " + e.getMessage(), e);
        }
    }

    /** Converte CSV Silver (;, cabeçalho) para o mesmo formato de historico usado pelo avaliador. */
    private JsonNode csvParaGold(String conteudo) throws IOException {
        ObjectNode raiz = objectMapper.createObjectNode();
        for (String secao : new String[]{"cpu", "ram", "swap", "disco", "rede"}) {
            raiz.putObject(secao).putArray("historico");
        }
        try (CSVParser parser = CSVFormat.DEFAULT.builder().setDelimiter(';')
                .setHeader().setSkipHeaderRecord(true).setIgnoreSurroundingSpaces(true)
                .build().parse(new StringReader(conteudo))) {
            Map<String, Integer> colunas = parser.getHeaderMap();
            if (!colunas.containsKey("timestamp")) {
                throw new IOException("CSV sem coluna obrigatória timestamp");
            }
            for (CSVRecord linha : parser) {
                String ts = linha.get("timestamp").trim();
                try { LocalDateTime.parse(ts, FORMATO); }
                catch (DateTimeParseException e) { continue; }
                for (String secao : new String[]{"cpu", "ram", "swap", "disco", "rede"}) {
                    ArrayNode historico = (ArrayNode) raiz.path(secao).path("historico");
                    ObjectNode ponto = historico.addObject();
                    ponto.put("timestamp", ts);
                    for (String campo : camposDaSecao(secao)) {
                        if (!colunas.containsKey(campo)) continue;
                        String valor = linha.get(campo).trim();
                        if (valor.isEmpty() || valor.equalsIgnoreCase("NA")) continue;
                        try { ponto.put(campo, Double.parseDouble(valor)); }
                        catch (NumberFormatException ignored) { /* célula inválida não gera alerta */ }
                    }
                }
            }
        } catch (IllegalArgumentException e) {
            throw new IOException("CSV Silver inválido: " + e.getMessage(), e);
        }
        return raiz;
    }

    private String[] camposDaSecao(String secao) {
        return switch (secao) {
            case "cpu" -> new String[]{"cpu_percent", "load_1m", "cpu_iowait_pct"};
            case "ram" -> new String[]{"ram_percent"};
            case "swap" -> new String[]{"swap_percent", "swap_sout_mb_s"};
            case "disco" -> new String[]{
                    "disco_percent", "disco_leitura_bytes_s", "disco_escrita_bytes_s",
                    "disco_leitura_mb_s", "disco_escrita_mb_s", "disco_latencia_ms", "disco_iops_total"
            };
            case "rede" -> new String[]{
                    "rede_download_bytes_s", "rede_upload_bytes_s",
                    "rede_download_mb_m", "rede_upload_mb_m",
                    "globalping_latencia_ms", "globalping_perda_pacotes",
                    "rede_established_pct", "rede_perda_pacotes_local",
                    "rede_download_mil_pacotes_m", "rede_upload_mil_pacotes_m"
            };
            default -> new String[0];
        };
    }

    /** Todos os registros do histórico da métrica, em ordem de tempo (pontos nulos ou inválidos são ignorados). */
    public List<Ponto> serie(JsonNode gold, Fonte fonte) {
        List<Ponto> pontos = new ArrayList<>();

        for (JsonNode registro : gold.path(fonte.getSecao()).path("historico")) {
            JsonNode valor = registro.path(fonte.getCampo());
            if (!valor.isNumber()) {
                continue; // campo ausente ou null: nada a avaliar neste ponto
            }
            try {
                LocalDateTime ts = LocalDateTime.parse(registro.path("timestamp").asText(), FORMATO);
                pontos.add(new Ponto(ts, valor.asDouble() * fonte.getFator()));
            } catch (DateTimeParseException e) {
                // DateTimeParseException: o "timestamp" está ausente ou fora do formato yyyy-MM-dd HH:mm:ss.
                // Sem horário não dá para posicionar o ponto na linha do tempo, então ele é descartado.
            }
        }

        ordenar(pontos);
        return pontos;
    }

    /** Retorna os timestamps únicos e ordenados da série histórica (para detecção de lacunas de downtime). */
    public List<LocalDateTime> timestampsSerie(JsonNode gold) {
        if (gold == null) {
            return List.of();
        }
        TreeSet<LocalDateTime> unicos = new TreeSet<>();
        for (String secao : new String[]{"cpu", "ram", "disco", "rede", "swap"}) {
            JsonNode hist = gold.path(secao).path("historico");
            if (!hist.isArray() || hist.isEmpty()) {
                continue;
            }
            for (JsonNode registro : hist) {
                String tsTexto = textoOuNulo(registro.path("timestamp"));
                if (Formatador.textoVazio(tsTexto)) {
                    continue;
                }
                try {
                    unicos.add(LocalDateTime.parse(tsTexto.trim(), FORMATO));
                } catch (DateTimeParseException ignored) {
                    // Ignora ponto com timestamp inválido
                }
            }
            if (!unicos.isEmpty()) {
                break;
            }
        }
        return new ArrayList<>(unicos);
    }

    /** Ordena os pontos do mais antigo para o mais novo (insertion sort, estável, escrito com for/while). */
    private void ordenar(List<Ponto> pontos) {
        for (Integer i = 1; i < pontos.size(); i++) {
            Ponto atual = pontos.get(i);
            Integer j = i - 1;
            while (j >= 0 && pontos.get(j).getTs().isAfter(atual.getTs())) {
                pontos.set(j + 1, pontos.get(j));
                j = j - 1;
            }
            pontos.set(j + 1, atual);
        }
    }

    /**
     * Retorna o timestamp da última atualização de telemetria no Gold (ou Silver convertido).
     * Tenta primeiro maquina.ultimo_registro e, se ausente, busca o maior timestamp no histórico.
     */
    public LocalDateTime ultimoRegistro(JsonNode gold) {
        if (gold == null) {
            return null;
        }
        String ultimoTexto = textoOuNulo(gold.path("maquina").path("ultimo_registro"));
        if (!Formatador.textoVazio(ultimoTexto)) {
            try {
                return LocalDateTime.parse(ultimoTexto.trim(), FORMATO);
            } catch (DateTimeParseException ignored) {
                // Se ultimo_registro vier em formato inválido, tenta extrair do histórico.
            }
        }

        LocalDateTime maior = null;
        for (String secao : new String[]{"cpu", "ram", "swap", "disco", "rede"}) {
            for (JsonNode registro : gold.path(secao).path("historico")) {
                String tsTexto = textoOuNulo(registro.path("timestamp"));
                if (Formatador.textoVazio(tsTexto)) {
                    continue;
                }
                try {
                    LocalDateTime ts = LocalDateTime.parse(tsTexto.trim(), FORMATO);
                    if (maior == null || ts.isAfter(maior)) {
                        maior = ts;
                    }
                } catch (DateTimeParseException ignored) {
                    // Ignora pontos sem timestamp válido.
                }
            }
        }
        return maior;
    }

    /**
     * Varre as pastas Gold e Silver locais e lista as máquinas encontradas.
     * Usado no modo sem banco de dados, onde não há tabela de instâncias para consultar.
     */
    public List<MaquinaGold> listarMaquinasLocais() {
        Map<String, MaquinaGold> maquinasPorChave = new LinkedHashMap<>();

        File raizGold = new File(config.getGoldDirLocal());
        File[] entradasGold = raizGold.listFiles(); // null quando a pasta não existe
        if (entradasGold == null) {
            System.err.println("[AVISO] Pasta Gold local não encontrada: " + config.getGoldDirLocal());
        } else {
            ordenarPorNome(entradasGold);
            for (File entrada : entradasGold) {
                if (entrada.isDirectory()) {
                    File[] arquivos = entrada.listFiles();
                    if (arquivos == null) {
                        continue;
                    }
                    ordenarPorNome(arquivos);
                    for (File arquivo : arquivos) {
                        if (arquivo.isFile() && arquivo.getName().endsWith("_sistema.json")) {
                            lerMaquinaGoldLocal(entrada.getName(), arquivo, maquinasPorChave);
                        } else if (arquivo.isDirectory()) {
                            File atual = new File(arquivo, "atual.json");
                            File dash = new File(arquivo, "dashboard.json");
                            if (atual.isFile()) {
                                lerMaquinaGoldLocal(entrada.getName(), atual, maquinasPorChave);
                            } else if (dash.isFile()) {
                                lerMaquinaGoldLocal(entrada.getName(), dash, maquinasPorChave);
                            }
                        }
                    }
                } else if (entrada.isFile() && entrada.getName().endsWith("_sistema.json")) {
                    lerMaquinaGoldLocal(null, entrada, maquinasPorChave);
                }
            }
        }

        String dirSilver = obterDirSilverLocal();
        File raizSilver = new File(dirSilver);
        File[] entradasSilver = raizSilver.listFiles();
        if (entradasSilver != null) {
            ordenarPorNome(entradasSilver);
            for (File entrada : entradasSilver) {
                if (entrada.isDirectory()) {
                    File[] arquivos = entrada.listFiles();
                    if (arquivos == null) {
                        continue;
                    }
                    ordenarPorNome(arquivos);
                    for (File arquivo : arquivos) {
                        if (arquivo.isFile() && arquivo.getName().endsWith("_sistema.csv")) {
                            lerMaquinaSilverLocal(entrada.getName(), arquivo, maquinasPorChave);
                        }
                    }
                } else if (entrada.isFile() && entrada.getName().endsWith("_sistema.csv")) {
                    lerMaquinaSilverLocal(null, entrada, maquinasPorChave);
                }
            }
        }

        return new ArrayList<>(maquinasPorChave.values());
    }

    private void lerMaquinaGoldLocal(String pastaEmpresaPadrao, File arquivo, Map<String, MaquinaGold> destino) {
        try {
            JsonNode gold = objectMapper.readTree(arquivo);
            String empresaId = pastaEmpresaPadrao;
            if (Formatador.textoVazio(empresaId)) {
                empresaId = textoOuNulo(gold.path("empresa").path("id"));
                if (Formatador.textoVazio(empresaId)) {
                    empresaId = "local";
                } else {
                    empresaId = nomeSeguro(empresaId);
                }
            }
            String nomeBase = ("atual.json".equals(arquivo.getName()) || "dashboard.json".equals(arquivo.getName()))
                    && arquivo.getParentFile() != null
                    ? arquivo.getParentFile().getName()
                    : arquivo.getName();
            MaquinaGold maquina = montarMaquina(empresaId, nomeBase, gold);
            String chave = empresaId + "|" + normalizar(maquina.getIdentificador());
            destino.putIfAbsent(chave, maquina);
        } catch (IOException e) {
            // IOException: arquivo Gold ilegível ou com JSON inválido (ex.: ETL ainda gravando). Pula só ele.
            System.err.println("[AVISO] Gold ilegível (" + arquivo.getPath() + "): " + e.getMessage());
        }
    }

    private void lerMaquinaSilverLocal(String pastaEmpresaPadrao, File arquivo, Map<String, MaquinaGold> destino) {
        try {
            String conteudo = Files.readString(arquivo.toPath(), StandardCharsets.UTF_8);
            String empresaId = pastaEmpresaPadrao;
            String empresaNome = null;
            String identificador = null;
            String nomeMaquina = null;

            try (CSVParser parser = CSVFormat.DEFAULT.builder().setDelimiter(';')
                    .setHeader().setSkipHeaderRecord(true).setIgnoreSurroundingSpaces(true)
                    .build().parse(new StringReader(conteudo))) {
                Map<String, Integer> colunas = parser.getHeaderMap();
                for (CSVRecord linha : parser) {
                    if (Formatador.textoVazio(empresaId) && colunas.containsKey("empresa_id")) {
                        String valor = linha.get("empresa_id");
                        if (!Formatador.textoVazio(valor)) {
                            empresaId = nomeSeguro(valor.trim());
                        }
                    }
                    if (empresaNome == null && colunas.containsKey("empresa_nome")) {
                        String valor = linha.get("empresa_nome");
                        if (!Formatador.textoVazio(valor)) {
                            empresaNome = valor.trim();
                        }
                    }
                    if (identificador == null && colunas.containsKey("identifier")) {
                        String valor = linha.get("identifier");
                        if (!Formatador.textoVazio(valor)) {
                            identificador = valor.trim();
                        }
                    }
                    if (nomeMaquina == null && colunas.containsKey("vm_nome")) {
                        String valor = linha.get("vm_nome");
                        if (!Formatador.textoVazio(valor)) {
                            nomeMaquina = valor.trim();
                        }
                    }
                    if (identificador != null && empresaNome != null) {
                        break;
                    }
                }
            }

            if (Formatador.textoVazio(empresaId)) {
                empresaId = "local";
            }
            if (Formatador.textoVazio(identificador)) {
                String nomeArquivo = arquivo.getName();
                identificador = nomeArquivo.substring(0, nomeArquivo.length() - 12); // remove "_sistema.csv"
            }

            String chave = empresaId + "|" + normalizar(identificador);
            destino.putIfAbsent(chave, new MaquinaGold(empresaId, empresaNome, identificador, nomeMaquina));
        } catch (IOException | IllegalArgumentException e) {
            System.err.println("[AVISO] Silver ilegível (" + arquivo.getPath() + "): " + e.getMessage());
        }
    }

    /** Monta a MaquinaGold com os dados do próprio JSON (usa o nome do arquivo/pasta se o JSON não trouxer o identificador). */
    private MaquinaGold montarMaquina(String pastaEmpresa, String nomeArquivo, JsonNode gold) {
        String identificador = textoOuNulo(gold.path("maquina").path("identifier"));
        if (identificador == null) {
            if (nomeArquivo.endsWith("_sistema.json") && nomeArquivo.length() > 13) {
                identificador = nomeArquivo.substring(0, nomeArquivo.length() - 13);
            } else {
                identificador = nomeArquivo.replace(".json", "");
            }
        }
        return new MaquinaGold(
                pastaEmpresa,
                textoOuNulo(gold.path("empresa").path("nome")),
                identificador,
                textoOuNulo(gold.path("maquina").path("nome")));
    }

    /** Devolve o texto do nó JSON, ou null se ele não existir, for null ou não for texto. */
    private String textoOuNulo(JsonNode no) {
        if (no.isTextual()) {
            return no.asText();
        }
        return null;
    }

    /** Ordena um vetor de arquivos pelo nome (insertion sort) para o resultado ser sempre na mesma ordem. */
    private void ordenarPorNome(File[] arquivos) {
        for (Integer i = 1; i < arquivos.length; i++) {
            File atual = arquivos[i];
            Integer j = i - 1;
            while (j >= 0 && arquivos[j].getName().compareTo(atual.getName()) > 0) {
                arquivos[j + 1] = arquivos[j];
                j = j - 1;
            }
            arquivos[j + 1] = atual;
        }
    }

    // ==================================================================
    // GETTERS & SETTERS
    // ==================================================================

    public Config getConfig() {
        return config;
    }

    public S3Client getS3Client() {
        return s3Client;
    }

    public ObjectMapper getObjectMapper() {
        return objectMapper;
    }

    // ==================================================================
    // TOSTRING
    // ==================================================================

    @Override
    public String toString() {
        return "GoldReader{config=" + config
                + ", s3Client=" + s3Client
                + ", objectMapper=" + objectMapper + "}";
    }

}
