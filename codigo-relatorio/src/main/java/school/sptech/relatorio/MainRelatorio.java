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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Ponto de entrada CLI do gerador mensal de relatórios em PDF (agendado via cron).
 *
 * Exemplos de uso:
 *   java -jar track-relatorio.jar
 *   java -jar track-relatorio.jar --mes 2026-11
 *   java -jar track-relatorio.jar --offline --mes 2026-11 --alertas-local ./alertas.json --saida-local ./relatorios-gerados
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

        System.out.println("=== TrackCommerce — Gerador Mensal de Relatórios (PDF) ===");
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
            JsonNode alertasJson = dados.lerAlertasJson();
            if (alertasJson == null) {
                System.out.println("[AVISO] alertas.json não encontrado (S3/local). Relatórios serão gerados sem ocorrências.");
            }

            List<InstanciaInfo> instancias = dados.listarInstanciasAtivas(alertasJson);
            if (instancias.isEmpty()) {
                System.out.println("[AVISO] Nenhuma instância encontrada para geração de relatório.");
                return;
            }

            Map<String, JsonNode> cachePricingPorEmpresa = new HashMap<>();

            for (InstanciaInfo inst : instancias) {
                try {
                    String idEmp = inst.getIdEmpresa();
                    String idCan = inst.getIdentificadorCanonico();

                    JsonNode atualJson = dados.lerAtualInstancia(idEmp, idCan);
                    JsonNode pricingJson = cachePricingPorEmpresa.computeIfAbsent(idEmp, dados::lerPricingEmpresa);

                    ResumoRelatorio resumo = calculadora.calcularMesFechado(
                            inst, mesAlvo, alertasJson, atualJson, pricingJson, agora);

                    String xhtml = htmlBuilder.construirXhtml(resumo);
                    byte[] pdfBytes = pdfService.gerarPdf(xhtml);

                    if (gravarLocal) {
                        Path caminhoLocal = dados.salvarPdfLocal(idEmp, idCan, mesAlvo.toString(), pdfBytes);
                        System.out.println("[OK][LOCAL] " + inst.getNome() + " -> " + caminhoLocal + " (" + pdfBytes.length + " bytes)");
                    }

                    if (config.s3Ativo()) {
                        String destinoS3 = dados.enviarPdfS3(idEmp, idCan, mesAlvo.toString(), pdfBytes);
                        System.out.println("[OK][S3]    " + inst.getNome() + " -> " + destinoS3 + " (" + pdfBytes.length + " bytes)");
                    }

                    gerados++;
                } catch (Exception e) {
                    erros++;
                    System.err.println("[ERRO] Falha ao gerar relatório da instância '" + inst.getNome() + "': " + e.getMessage());
                    e.printStackTrace(System.err);
                }
            }
        } catch (Exception e) {
            System.err.println("[ERRO FATAL] " + e.getMessage());
            e.printStackTrace(System.err);
            System.exit(1);
        }

        System.out.println("=== Concluído: " + gerados + " relatório(s) gerado(s), " + erros + " erro(s) ===");
        if (erros > 0) {
            System.exit(2);
        }
    }
}
