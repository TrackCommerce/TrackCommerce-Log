package school.sptech.relatorio.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import school.sptech.relatorio.config.ConfigRelatorio;
import school.sptech.relatorio.model.InstanciaInfo;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Responsável pela leitura de instâncias (MySQL com fallback via alertas.json),
 * leitura de JSONs do S3 Gold por empresa (<id_empresa>/alertas.json, pricing_history.json,
 * atual.json e historico/<YYYY-MM-DD>.json) e upload do PDF mensal consolidado da empresa
 * em <id_empresa>/relatorios/<YYYY-MM>.pdf.
 */
public class DadosRelatorioService implements AutoCloseable {

    private final ConfigRelatorio config;
    private final ObjectMapper mapper;
    private S3Client s3Client;

    public DadosRelatorioService(ConfigRelatorio config) {
        this.config = config;
        this.mapper = new ObjectMapper();
    }

    private S3Client obterClienteS3() {
        if (!config.s3Ativo()) {
            return null;
        }
        if (s3Client == null) {
            s3Client = S3Client.builder()
                    .region(Region.of(config.getAwsRegion()))
                    .build();
        }
        return s3Client;
    }

    /**
     * Lista instâncias ativas do MySQL (alinhado ao Script_BD2.sql, incluindo valor_por_established).
     * Em modo offline ou caso o banco esteja inacessível, deriva a lista a partir de alertas.json local.
     */
    public List<InstanciaInfo> listarInstanciasAtivas(JsonNode alertasFallbackLocal) {
        if (config.bancoAtivo()) {
            List<InstanciaInfo> doBanco = consultarInstanciasNoBanco();
            if (!doBanco.isEmpty()) {
                return doBanco;
            }
            System.out.println("[DADOS] Nenhuma instância retornada do MySQL; usando fallback de alertas.json.");
        }
        return derivarInstanciasDeAlertas(alertasFallbackLocal);
    }

    private List<InstanciaInfo> consultarInstanciasNoBanco() {
        List<InstanciaInfo> lista = new ArrayList<>();
        String sql = "SELECT i.id_instancia, i.fk_empresa, e.razao_social, i.nome, i.descricao, "
                + "i.identificador, i.valor_por_established "
                + "FROM instancia i "
                + "INNER JOIN empresa e ON e.id_empresa = i.fk_empresa "
                + "WHERE i.ativo = 1 "
                + "ORDER BY e.id_empresa, i.nome";

        try (Connection conn = DriverManager.getConnection(config.getDbUrl(), config.getDbUser(), config.getDbPass());
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {

            while (rs.next()) {
                Object valObj = rs.getObject("valor_por_established");
                Double valorEst = valObj != null ? rs.getDouble("valor_por_established") : null;
                lista.add(new InstanciaInfo(
                        rs.getInt("id_instancia"),
                        String.valueOf(rs.getInt("fk_empresa")),
                        rs.getString("razao_social"),
                        rs.getString("nome"),
                        rs.getString("descricao"),
                        rs.getString("identificador"),
                        valorEst
                ));
            }
            System.out.println("[DADOS] Instâncias ativas carregadas do MySQL: " + lista.size());
        } catch (Exception e) {
            System.err.println("[DADOS] Aviso ao consultar MySQL (" + e.getMessage() + ").");
        }
        return lista;
    }

    private List<InstanciaInfo> derivarInstanciasDeAlertas(JsonNode alertasJson) {
        List<InstanciaInfo> lista = new ArrayList<>();
        if (alertasJson == null) {
            return lista;
        }
        JsonNode maquinas = alertasJson.path("AlertasDias").path("maquinas");
        if (!maquinas.isArray()) {
            return lista;
        }

        Map<String, InstanciaInfo> porChave = new LinkedHashMap<>();
        int sequencia = 1;
        for (JsonNode maq : maquinas) {
            String uuid = texto(maq, "uuid");
            if (uuid.isEmpty()) {
                continue;
            }
            String idEmpresa = texto(maq, "idEmpresa");
            if (idEmpresa.isEmpty()) {
                idEmpresa = texto(maq, "fkEmpresa");
            }
            if (idEmpresa.isEmpty()) {
                idEmpresa = "1";
            }
            String empresa = texto(maq, "empresa");
            if (empresa.isEmpty()) {
                empresa = "Empresa #" + idEmpresa;
            }
            String nome = texto(maq, "nome");
            if (nome.isEmpty()) {
                nome = uuid;
            }
            String descricao = texto(maq, "descricao");
            Double valorEst = maq.has("valorPorEstablished") && maq.get("valorPorEstablished").isNumber()
                    ? maq.get("valorPorEstablished").asDouble() : null;

            String chave = idEmpresa + "::" + InstanciaInfo.normalizarIdentificador(uuid);
            if (!porChave.containsKey(chave)) {
                porChave.put(chave, new InstanciaInfo(sequencia++, idEmpresa, empresa, nome, descricao, uuid, valorEst));
            }
        }
        lista.addAll(porChave.values());
        System.out.println("[DADOS] Instâncias derivadas de alertas.json: " + lista.size());
        return lista;
    }

    /** Lê o alertas.json local/global (usado como fallback de descoberta em modo offline). */
    public JsonNode lerAlertasJsonGlobal() {
        List<String> chaves = new ArrayList<>();
        if (config.getAlertasS3Key() != null && !config.getAlertasS3Key().isBlank()) {
            chaves.add(limparChave(config.getAlertasS3Key()));
        }
        chaves.add("alertas.json");
        if (config.getGoldPrefix() != null && !config.getGoldPrefix().isBlank()) {
            chaves.add(limparChave(config.getGoldPrefix() + "/alertas.json"));
        }
        return lerJsonS3OuLocal(chaves, Paths.get(config.getAlertasJsonLocal()));
    }

    /**
     * Lê o alertas.json específico da empresa (padrão real do codigo-log: <GOLD_PREFIX>/<id_empresa>/alertas.json
     * ou <id_empresa>/alertas.json), mantendo fallback para o arquivo global/local em testes.
     */
    public JsonNode lerAlertasEmpresa(String idEmpresa) {
        List<String> chaves = new ArrayList<>();
        if (config.getGoldPrefix() != null && !config.getGoldPrefix().isBlank()) {
            chaves.add(limparChave(config.getGoldPrefix() + "/" + idEmpresa + "/alertas.json"));
        }
        chaves.add(idEmpresa + "/alertas.json");
        chaves.add("track-commerce/gold/" + idEmpresa + "/alertas.json");
        if (config.getAlertasS3Key() != null && !config.getAlertasS3Key().isBlank()) {
            chaves.add(limparChave(config.getAlertasS3Key()));
        }
        chaves.add("alertas.json");

        Path localEmpresa = Paths.get(config.getGoldDirLocal(), idEmpresa, "alertas.json");
        Path localFallback = Files.isRegularFile(localEmpresa)
                ? localEmpresa
                : Paths.get(config.getAlertasJsonLocal());
        return lerJsonS3OuLocal(chaves, localFallback);
    }

    public JsonNode lerAtualInstancia(String idEmpresa, String idCanonico) {
        if (idCanonico == null || idCanonico.isBlank()) {
            return null;
        }
        List<String> chaves = new ArrayList<>();
        chaves.add(montarChaveComPrefixo(idEmpresa + "/" + idCanonico + "/atual.json"));
        chaves.add(idEmpresa + "/" + idCanonico + "/atual.json");
        chaves.add(montarChaveComPrefixo(idEmpresa + "/" + idCanonico + "/dashboard.json"));
        chaves.add(idEmpresa + "/" + idCanonico + "/dashboard.json");

        Path local = Paths.get(config.getGoldDirLocal(), idEmpresa, idCanonico, "atual.json");
        return lerJsonS3OuLocal(chaves, local);
    }

    /**
     * Lê todos os arquivos diários de histórico (<YYYY-MM-DD>.json) de uma instância na competência
     * informada, retornando um mapa ordenado por data ("YYYY-MM-DD" -> JsonNode).
     */
    public Map<String, JsonNode> lerHistoricosMesInstancia(String idEmpresa, String idCanonico, YearMonth competencia) {
        Map<String, JsonNode> porData = new TreeMap<>();
        if (idCanonico == null || idCanonico.isBlank() || competencia == null) {
            return porData;
        }

        String prefixoMes = competencia.toString() + "-"; // ex.: 2026-11-
        S3Client client = obterClienteS3();

        if (client != null) {
            List<String> prefixosBusca = new ArrayList<>();
            prefixosBusca.add(montarChaveComPrefixo(idEmpresa + "/" + idCanonico + "/historico/" + prefixoMes));
            String semPrefixo = limparChave(idEmpresa + "/" + idCanonico + "/historico/" + prefixoMes);
            if (!prefixosBusca.contains(semPrefixo)) {
                prefixosBusca.add(semPrefixo);
            }

            for (String prefixo : prefixosBusca) {
                try {
                    String continuationToken = null;
                    do {
                        ListObjectsV2Request.Builder reqBuilder = ListObjectsV2Request.builder()
                                .bucket(config.getAwsBucketGold())
                                .prefix(prefixo);
                        if (continuationToken != null) {
                            reqBuilder.continuationToken(continuationToken);
                        }
                        ListObjectsV2Response resp = client.listObjectsV2(reqBuilder.build());
                        for (S3Object obj : resp.contents()) {
                            String key = obj.key();
                            if (key == null || !key.endsWith(".json")) {
                                continue;
                            }
                            String nomeArq = key.substring(key.lastIndexOf('/') + 1);
                            String dataStr = nomeArq.substring(0, nomeArq.length() - 5);
                            if (porData.containsKey(dataStr)) {
                                continue;
                            }
                            JsonNode doc = lerObjetoS3(client, key);
                            if (doc != null) {
                                porData.put(dataStr, doc);
                            }
                        }
                        continuationToken = resp.isTruncated() ? resp.nextContinuationToken() : null;
                    } while (continuationToken != null);

                    if (!porData.isEmpty()) {
                        return porData;
                    }
                } catch (Exception e) {
                    System.err.println("[S3] Aviso ao listar históricos em " + prefixo + ": " + e.getMessage());
                }
            }
        }

        // Fallback local: <goldDirLocal>/<idEmpresa>/<idCanonico>/historico/<YYYY-MM>-*.json
        Path pastaHist = Paths.get(config.getGoldDirLocal(), idEmpresa, idCanonico, "historico");
        if (Files.isDirectory(pastaHist)) {
            try (Stream<Path> arquivos = Files.list(pastaHist)) {
                arquivos.filter(Files::isRegularFile)
                        .filter(p -> {
                            String nome = p.getFileName().toString();
                            return nome.startsWith(prefixoMes) && nome.endsWith(".json");
                        })
                        .sorted()
                        .forEach(p -> {
                            String nome = p.getFileName().toString();
                            String dataStr = nome.substring(0, nome.length() - 5);
                            try {
                                String texto = Files.readString(p, StandardCharsets.UTF_8);
                                porData.put(dataStr, mapper.readTree(texto));
                            } catch (Exception e) {
                                System.err.println("[LOCAL] Falha ao ler histórico " + p + ": " + e.getMessage());
                            }
                        });
            } catch (IOException e) {
                System.err.println("[LOCAL] Falha ao listar pasta de históricos " + pastaHist + ": " + e.getMessage());
            }
        }
        return porData;
    }

    public JsonNode lerPricingEmpresa(String idEmpresa) {
        List<String> chaves = new ArrayList<>();
        chaves.add(montarChaveComPrefixo(idEmpresa + "/pricing_history.json"));
        chaves.add(idEmpresa + "/pricing_history.json");

        Path local = Paths.get(config.getGoldDirLocal(), idEmpresa, "pricing_history.json");
        return lerJsonS3OuLocal(chaves, local);
    }

    /**
     * Envia o PDF mensal consolidado da empresa para o S3 Gold em:
     * <idEmpresa>/relatorios/<YYYY-MM>.pdf (com prefixo opcional GOLD_PREFIX).
     */
    public String enviarPdfEmpresaS3(String idEmpresa, String mesCodigo, byte[] pdfBytes) {
        S3Client client = obterClienteS3();
        if (client == null) {
            return null;
        }
        String chave = montarChaveComPrefixo(idEmpresa + "/relatorios/" + mesCodigo + ".pdf");
        PutObjectRequest req = PutObjectRequest.builder()
                .bucket(config.getAwsBucketGold())
                .key(chave)
                .contentType("application/pdf")
                .contentDisposition("attachment; filename=\"relatorio-empresa-" + idEmpresa + "-" + mesCodigo + ".pdf\"")
                .build();
        client.putObject(req, RequestBody.fromBytes(pdfBytes));
        return "s3://" + config.getAwsBucketGold() + "/" + chave;
    }

    /**
     * Salva o PDF mensal consolidado da empresa em disco mantendo exatamente a hierarquia do S3:
     * <saidaLocal>/<idEmpresa>/relatorios/<YYYY-MM>.pdf
     */
    public Path salvarPdfEmpresaLocal(String idEmpresa, String mesCodigo, byte[] pdfBytes) throws IOException {
        Path destino = Paths.get(config.getSaidaLocal(), idEmpresa, "relatorios", mesCodigo + ".pdf");
        Files.createDirectories(destino.getParent());
        Files.write(destino, pdfBytes);
        return destino;
    }

    private JsonNode lerObjetoS3(S3Client client, String chave) {
        try {
            GetObjectRequest req = GetObjectRequest.builder()
                    .bucket(config.getAwsBucketGold())
                    .key(chave)
                    .build();
            ResponseBytes<GetObjectResponse> bytes = client.getObjectAsBytes(req);
            String jsonTexto = bytes.asString(StandardCharsets.UTF_8);
            return mapper.readTree(jsonTexto);
        } catch (NoSuchKeyException ignored) {
            return null;
        } catch (S3Exception e) {
            if (e.statusCode() != 404) {
                System.err.println("[S3] Erro ao ler s3://" + config.getAwsBucketGold() + "/" + chave + ": " + e.getMessage());
            }
            return null;
        } catch (Exception e) {
            System.err.println("[S3] Falha ao processar s3://" + config.getAwsBucketGold() + "/" + chave + ": " + e.getMessage());
            return null;
        }
    }

    private JsonNode lerJsonS3OuLocal(List<String> chavesS3, Path caminhoLocal) {
        S3Client client = obterClienteS3();
        if (client != null) {
            List<String> chavesUnicas = new ArrayList<>();
            for (String c : chavesS3) {
                String limpa = limparChave(c);
                if (!limpa.isEmpty() && !chavesUnicas.contains(limpa)) {
                    chavesUnicas.add(limpa);
                }
            }
            for (String chave : chavesUnicas) {
                JsonNode doc = lerObjetoS3(client, chave);
                if (doc != null) {
                    return doc;
                }
            }
        }

        if (caminhoLocal != null && Files.isRegularFile(caminhoLocal)) {
            try {
                String texto = Files.readString(caminhoLocal, StandardCharsets.UTF_8);
                return mapper.readTree(texto);
            } catch (Exception e) {
                System.err.println("[LOCAL] Falha ao ler " + caminhoLocal + ": " + e.getMessage());
            }
        }
        return null;
    }

    private String montarChaveComPrefixo(String relativo) {
        String limpo = limparChave(relativo);
        String prefixo = config.getGoldPrefix();
        if (prefixo == null || prefixo.isBlank()) {
            return limpo;
        }
        return limparChave(prefixo) + "/" + limpo;
    }

    private static String limparChave(String chave) {
        if (chave == null) return "";
        return chave.trim().replaceAll("^/+|/+$", "");
    }

    private static String texto(JsonNode node, String campo) {
        if (node == null || !node.has(campo) || node.get(campo).isNull()) {
            return "";
        }
        return node.get(campo).asText("").trim();
    }

    @Override
    public void close() {
        if (s3Client != null) {
            s3Client.close();
            s3Client = null;
        }
    }
}