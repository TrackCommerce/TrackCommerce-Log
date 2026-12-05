package school.sptech.relatorio;

import com.fasterxml.jackson.databind.JsonNode;
import school.sptech.relatorio.config.ConfigRelatorio;
import school.sptech.relatorio.model.InstanciaInfo;
import school.sptech.relatorio.model.ResumoRelatorio;
import school.sptech.relatorio.service.CalculadoraMetricasService;
import school.sptech.relatorio.service.DadosRelatorioService;
import school.sptech.relatorio.service.HtmlRelatorioBuilder;
import school.sptech.relatorio.service.PdfGeneratorService;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Ponto de entrada CLI do gerador mensal de relatórios consolidados por empresa (agendado via cron).
 * Gera 1 PDF consolidado abrangendo TODOS os servidores de cada empresa no mês anterior fechado
 * e publica em s3://<AWS_BUCKET_GOLD>/<id_empresa>/relatorios/<YYYY-MM>.pdf.
 */
public class MainRelatorio {

    public static void main(String[] args) {
        ConfigRelatorio config = ConfigRelatorio.carregar();
        YearMonth mesAlvo = YearMonth.now().minusMonths(1); // Padrão: mês anterior fechado
        boolean salvarLocalForcado = false;

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            switch (arg) {
                case "--offline" -> config.setModoOffline(true);
                case "--salvar-local" -> salvarLocalForcado = true;
                case "--mes" -> {
                    if (i + 1 < args.length) {
                        mesAlvo = YearMonth.parse(args[++i].trim());
                    }
                }
                case "--alertas-local" -> {
                    if (i + 1 < args.length) {
                        config.setAlertasJsonLocal(args[++i].trim());
                    }
                }
                case "--gold-local" -> {
                    if (i + 1 < args.length) {
                        config.setGoldDirLocal(args[++i].trim());
                    }
                }
                case "--saida-local" -> {
                    if (i + 1 < args.length) {
                        config.setSaidaLocal(args[++i].trim());
                        salvarLocalForcado = true;
                    }
                }
                default -> {
                    if (arg.startsWith("--mes=")) {
                        mesAlvo = YearMonth.parse(arg.substring("--mes=".length()).trim());
                    }
                }
            }
        }

        boolean gravarLocal = config.isModoOffline() || !config.s3Ativo() || salvarLocalForcado;

        System.out.println("=== TrackCommerce — Gerador Mensal Consolidado por Empresa (PDF) ===");
        System.out.println("Competência alvo: " + mesAlvo + " (" + CalculadoraMetricasService.formatarMesRotulo(mesAlvo) + ")");
        System.out.println("Modo offline: " + config.isModoOffline()
                + " | MySQL: " + config.bancoAtivo()
                + " | S3 Gold: " + config.s3Ativo());

        CalculadoraMetricasService calculadora = new CalculadoraMetricasService();
        HtmlRelatorioBuilder htmlBuilder = new HtmlRelatorioBuilder();
        PdfGeneratorService pdfService = new PdfGeneratorService();
        LocalDateTime agora = LocalDateTime.now();

        int gerados = 0;
        int erros = 0;

        try (DadosRelatorioService dados = new DadosRelatorioService(config)) {
            JsonNode alertasGlobalFallback = config.bancoAtivo() ? null : dados.lerAlertasJsonGlobal();
            List<InstanciaInfo> instancias = dados.listarInstanciasAtivas(alertasGlobalFallback);

            if (instancias.isEmpty()) {
                System.out.println("[AVISO] Nenhuma instância encontrada para geração de relatório.");
                return;
            }

            // Agrupa todas as instâncias por idEmpresa (1 PDF consolidado por empresa)
            Map<String, List<InstanciaInfo>> porEmpresa = new LinkedHashMap<>();
            for (InstanciaInfo inst : instancias) {
                porEmpresa.computeIfAbsent(inst.getIdEmpresa(), k -> new ArrayList<>()).add(inst);
            }

            for (Map.Entry<String, List<InstanciaInfo>> entrada : porEmpresa.entrySet()) {
                String idEmpresa = entrada.getKey();
                List<InstanciaInfo> frota = entrada.getValue();
                String nomeEmpresa = frota.get(0).getEmpresa();

                try {
                    JsonNode alertasEmpresa = dados.lerAlertasEmpresa(idEmpresa);
                    if (alertasEmpresa == null) {
                        alertasEmpresa = alertasGlobalFallback;
                    }
                    JsonNode pricingJson = dados.lerPricingEmpresa(idEmpresa);

                    Map<String, JsonNode> atualPorInstancia = new HashMap<>();
                    Map<String, Map<String, JsonNode>> historicosPorInstancia = new HashMap<>();
                    for (InstanciaInfo inst : frota) {
                        String idCanonico = inst.getIdentificadorCanonico();
                        JsonNode atual = dados.lerAtualInstancia(idEmpresa, idCanonico);
                        if (atual != null) {
                            atualPorInstancia.put(idCanonico, atual);
                        }
                        Map<String, JsonNode> historicosMes = dados.lerHistoricosMesInstancia(idEmpresa, idCanonico, mesAlvo);
                        if (!historicosMes.isEmpty()) {
                            historicosPorInstancia.put(idCanonico, historicosMes);
                        }
                    }

                    ResumoRelatorio resumo = calculadora.calcularEmpresaMesFechado(
                            idEmpresa, nomeEmpresa, frota, mesAlvo,
                            alertasEmpresa, atualPorInstancia, historicosPorInstancia, pricingJson, agora);

                    String xhtml = htmlBuilder.construirXhtml(resumo);
                    byte[] pdfBytes = pdfService.gerarPdf(xhtml);

                    if (gravarLocal) {
                        Path caminhoLocal = dados.salvarPdfEmpresaLocal(idEmpresa, mesAlvo.toString(), pdfBytes);
                        System.out.println("[OK][LOCAL] Empresa " + idEmpresa + " (" + nomeEmpresa + ", "
                                + frota.size() + " srv) -> " + caminhoLocal + " (" + pdfBytes.length + " bytes)");
                    }

                    if (config.s3Ativo()) {
                        String destinoS3 = dados.enviarPdfEmpresaS3(idEmpresa, mesAlvo.toString(), pdfBytes);
                        System.out.println("[OK][S3]    Empresa " + idEmpresa + " (" + nomeEmpresa + ", "
                                + frota.size() + " srv) -> " + destinoS3 + " (" + pdfBytes.length + " bytes)");
                    }

                    gerados++;
                } catch (Exception e) {
                    erros++;
                    System.err.println("[ERRO] Falha ao gerar relatório da empresa " + idEmpresa + ": " + e.getMessage());
                    e.printStackTrace(System.err);
                }
            }
        } catch (Exception e) {
            System.err.println("[ERRO FATAL] " + e.getMessage());
            e.printStackTrace(System.err);
            System.exit(1);
        }

        System.out.println("=== Concluído: " + gerados + " relatório(s) consolidado(s) gerado(s), " + erros + " erro(s) ===");
        if (erros > 0) {
            System.exit(2);
        }
    }
}