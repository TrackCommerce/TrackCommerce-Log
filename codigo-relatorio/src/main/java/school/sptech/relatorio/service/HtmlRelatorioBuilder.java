package school.sptech.relatorio.service;

import school.sptech.relatorio.model.ResumoRelatorio;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

/**
 * Monta o documento XHTML 1.0 + CSS 2.1 com a identidade visual do TrackCommerce
 * para o relatório mensal consolidado dos servidores da empresa (focado no Gestor de Infraestrutura/TI),
 * incluindo análise de padrões mensais e previsibilidade.
 */
public class HtmlRelatorioBuilder {

    private static final String LOGO_DATA_URI = carregarLogoDataUri();

    private static String carregarLogoDataUri() {
        try (InputStream is = HtmlRelatorioBuilder.class.getResourceAsStream("/logo.png")) {
            if (is == null) return null;
            byte[] bytes = is.readAllBytes();
            return "data:image/png;base64," + Base64.getEncoder().encodeToString(bytes);
        } catch (Exception e) {
            return null;
        }
    }

    public String construirXhtml(ResumoRelatorio r) {
        StringBuilder sb = new StringBuilder(24000);
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        sb.append("<!DOCTYPE html PUBLIC \"-//W3C//DTD XHTML 1.0 Strict//EN\" ")
          .append("\"http://www.w3.org/TR/xhtml1/DTD/xhtml1-strict.dtd\">\n");
        sb.append("<html xmlns=\"http://www.w3.org/1999/xhtml\" lang=\"pt-BR\">\n");
        sb.append("<head>\n");
        sb.append("<meta http-equiv=\"Content-Type\" content=\"text/html; charset=UTF-8\" />\n");
        sb.append("<title>Relatório Mensal Consolidado - ").append(esc(r.empresa))
          .append(" - ").append(esc(r.mesRotulo)).append("</title>\n");
        sb.append("<style type=\"text/css\">\n");
        sb.append(cssDocumento());
        sb.append("</style>\n");
        sb.append("</head>\n");
        sb.append("<body>\n");

        // ==================== PÁGINA 1: VISÃO EXECUTIVA DOS SERVIDORES (GESTOR) ====================
        escreverCabecalho(sb, r);
        escreverSecaoFarolFrota(sb, r);
        escreverSecaoKpis(sb, r);
        escreverSecaoFinanceira(sb, r);
        escreverSecaoWaffles(sb, r);

        // ==================== PÁGINA 2: TOP 5, FINANCEIRO POR SERVIDOR E SÍNTESE ====================
        sb.append("<div class=\"quebra-pagina\">\n");
        escreverCabecalhoSecundario(sb, r, "Análise dos Servidores e Impacto Financeiro", "Ranking de Servidores e Custos com Quedas");
        escreverTabelaTop5(sb, r);
        escreverTabelaFinanceiroServidores(sb, r);
        escreverSecaoSintese(sb, r);
        sb.append("</div>\n");

        // ==================== PÁGINA 3: PADRÕES MENSAIS E PREVISIBILIDADE ====================
        sb.append("<div class=\"quebra-pagina\">\n");
        escreverCabecalhoSecundario(sb, r, "Inteligência Operacional e Previsibilidade", "Padrões Mensais de Alertas e Projeções");
        escreverSecaoPrevisibilidade(sb, r);
        escreverTabelaPadroesInstancias(sb, r);
        sb.append("</div>\n");

        // ==================== PÁGINA 4: ANEXO OPERACIONAL ====================
        sb.append("<div class=\"quebra-pagina\">\n");
        escreverCabecalhoSecundario(sb, r, "Anexo Operacional — Todos os Servidores", "Componentes e Principais Incidentes do Mês");
        escreverTabelaComponentes(sb, r);
        escreverTabelaIncidentes(sb, r);
        sb.append("</div>\n");

        sb.append("</body>\n</html>\n");
        return sb.toString();
    }

    private String cssDocumento() {
        return ""
            + "@page {\n"
            + "  size: A4 portrait;\n"
            + "  margin: 12mm 13mm 15mm 13mm;\n"
            + "  @bottom-left {\n"
            + "    content: \"TrackCommerce — Relatório Mensal Consolidado de Servidores\";\n"
            + "    font-family: Arial, Helvetica, sans-serif;\n"
            + "    font-size: 7.8pt;\n"
            + "    color: #243B5A;\n"
            + "  }\n"
            + "  @bottom-right {\n"
            + "    content: \"Página \" counter(page) \" de \" counter(pages);\n"
            + "    font-family: Arial, Helvetica, sans-serif;\n"
            + "    font-size: 7.8pt;\n"
            + "    color: #243B5A;\n"
            + "  }\n"
            + "}\n"
            + "body {\n"
            + "  font-family: Arial, Helvetica, sans-serif;\n"
            + "  font-size: 8.8pt;\n"
            + "  line-height: 1.35;\n"
            + "  color: #14213D;\n"
            + "  background-color: #ffffff;\n"
            + "  margin: 0;\n"
            + "  padding: 0;\n"
            + "}\n"
            + "table { border-collapse: collapse; }\n"
            + "h1 { font-size: 12.5pt; font-weight: bold; margin: 0 0 2px 0; color: #ffffff; }\n"
            + "h2 {\n"
            + "  font-size: 8.8pt;\n"
            + "  font-weight: bold;\n"
            + "  text-transform: uppercase;\n"
            + "  letter-spacing: 0.4px;\n"
            + "  color: #14213D;\n"
            + "  background-color: #E8EFF9;\n"
            + "  border-left: 4px solid #14213D;\n"
            + "  border-bottom: 1px solid #C5D3E8;\n"
            + "  padding: 4px 8px;\n"
            + "  margin: 10px 0 6px 0;\n"
            + "}\n"
            + "p { margin: 0 0 4px 0; }\n"
            + ".cabecalho-doc {\n"
            + "  width: 100%;\n"
            + "  background-color: #14213D;\n"
            + "  color: #ffffff;\n"
            + "  border-bottom: 3px solid #243B5A;\n"
            + "  margin-bottom: 8px;\n"
            + "}\n"
            + ".cabecalho-doc td { padding: 9px 11px; vertical-align: middle; }\n"
            + ".cabecalho-logo-cel { width: 44px; padding-right: 4px; }\n"
            + ".logo-img { width: 38px; height: 38px; border-radius: 6px; display: block; }\n"
            + ".logo-img-sec { width: 30px; height: 30px; border-radius: 5px; display: block; }\n"
            + ".cabecalho-esq { width: 61%; }\n"
            + ".cabecalho-dir { width: 32%; text-align: right; font-size: 7.8pt; color: #DCE6F5; line-height: 1.42; }\n"
            + ".marca { font-size: 7.5pt; font-weight: bold; color: #93B4E5; text-transform: uppercase; letter-spacing: 0.8px; margin-bottom: 2px; }\n"
            + ".subtitulo { font-size: 7.9pt; color: #E2E8F0; margin-top: 2px; }\n"
            + ".bloco-farol { width: 100%; border: 1px solid #B8C7E0; background-color: #F4F7FC; margin-top: 4px; }\n"
            + ".farol-geral-cel { width: 45%; padding: 8px 10px; vertical-align: top; border-right: 1px solid #C5D3E8; }\n"
            + ".farol-comp-cel { width: 55%; padding: 6px 10px; vertical-align: top; background-color: #FAFBFD; }\n"
            + ".semaforo-tabela { margin-bottom: 5px; }\n"
            + ".semaforo-tabela td { padding-right: 5px; vertical-align: middle; }\n"
            + ".luz { width: 12px; height: 12px; border-radius: 6px; border: 1px solid #94A3B8; background-color: #E2E8F0; font-size: 1px; line-height: 1px; }\n"
            + ".luz-verde { background-color: #15803d; border-color: #15803d; }\n"
            + ".luz-amarelo { background-color: #b45309; border-color: #b45309; }\n"
            + ".luz-vermelho { background-color: #b91c1c; border-color: #b91c1c; }\n"
            + ".status-principal { font-size: 11pt; font-weight: bold; color: #14213D; padding-left: 4px; }\n"
            + ".texto-resumo { font-size: 8pt; color: #243B5A; }\n"
            + ".frota-resumo-linha { font-size: 7.9pt; color: #243B5A; margin-top: 6px; padding-top: 5px; border-top: 1px solid #C5D3E8; }\n"
            + ".tab-mini-farois { width: 100%; }\n"
            + ".tab-mini-farois td { padding: 3px 4px; font-size: 8pt; border-bottom: 1px solid #E2E8F0; color: #14213D; }\n"
            + ".tab-mini-farois tr.ultima td { border-bottom: none; }\n"
            + ".ponto { width: 9px; height: 9px; border-radius: 5px; font-size: 1px; line-height: 1px; }\n"
            + ".st-verde { color: #15803d; font-weight: bold; }\n"
            + ".st-amarelo { color: #b45309; font-weight: bold; }\n"
            + ".st-vermelho { color: #b91c1c; font-weight: bold; }\n"
            + ".st-roxo { color: #6b21a8; font-weight: bold; }\n"
            + ".tab-kpis { width: 100%; border: 1px solid #B8C7E0; border-top: 3px solid #14213D; background-color: #F4F7FC; }\n"
            + ".tab-kpis td { width: 25%; padding: 7px 8px; border-right: 1px solid #C5D3E8; vertical-align: top; }\n"
            + ".tab-kpis td.ultima { border-right: none; }\n"
            + ".kpi-label { font-size: 7.1pt; font-weight: bold; color: #243B5A; text-transform: uppercase; }\n"
            + ".kpi-valor { font-size: 11.5pt; font-weight: bold; color: #14213D; margin: 2px 0; }\n"
            + ".kpi-sub { font-size: 7.2pt; color: #334E73; line-height: 1.3; }\n"
            + ".tab-waffles { width: 100%; margin-top: 2px; }\n"
            + ".tab-waffles td.col-waffle { width: 49%; vertical-align: top; border: 1px solid #B8C7E0; background-color: #F8FAFD; padding: 7px 8px; }\n"
            + ".tab-waffles td.col-espaco { width: 2%; }\n"
            + ".waffle-titulo { font-size: 8.3pt; font-weight: bold; color: #14213D; margin-bottom: 2px; }\n"
            + ".waffle-sub { font-size: 7.3pt; color: #334E73; margin-bottom: 5px; }\n"
            + ".waffle-layout { width: 100%; }\n"
            + ".waffle-grade-cel { width: 122px; vertical-align: top; }\n"
            + ".waffle-legenda-cel { vertical-align: top; padding-left: 8px; }\n"
            + ".waffle-grid { border-collapse: collapse; }\n"
            + ".waffle-grid td { width: 10px; height: 10px; border: 1.5px solid #F8FAFD; font-size: 1px; line-height: 1px; padding: 0; }\n"
            + ".legenda-tab { width: 100%; }\n"
            + ".legenda-tab td { padding: 2px 2px; font-size: 7.5pt; vertical-align: middle; color: #14213D; }\n"
            + ".legenda-cor { width: 9px; height: 9px; font-size: 1px; line-height: 1px; }\n"
            + ".legenda-pct { text-align: right; font-weight: bold; color: #14213D; white-space: nowrap; }\n"
            + ".tab-sintese { width: 100%; border: 1px solid #B8C7E0; background-color: #F4F7FC; }\n"
            + ".tab-sintese td { width: 50%; vertical-align: top; padding: 8px 10px; }\n"
            + ".tab-sintese td.dir { border-left: 1px solid #C5D3E8; background-color: #FAFBFD; }\n"
            + ".sintese-titulo { color: #14213D; font-size: 8.4pt; font-weight: bold; margin-bottom: 4px; border-bottom: 1px solid #C5D3E8; padding-bottom: 3px; }\n"
            + ".lista-simples { margin: 3px 0 0 0; padding-left: 14px; }\n"
            + ".lista-simples li { margin-bottom: 4px; font-size: 8pt; color: #1E293B; }\n"
            + ".quebra-pagina { page-break-before: always; }\n"
            + ".tab-dados { width: 100%; border: 1px solid #B8C7E0; margin-top: 4px; }\n"
            + ".tab-dados th {\n"
            + "  background-color: #14213D;\n"
            + "  color: #ffffff;\n"
            + "  font-size: 7.3pt;\n"
            + "  font-weight: bold;\n"
            + "  text-align: left;\n"
            + "  padding: 5px 5px;\n"
            + "  border-bottom: 2px solid #0B1426;\n"
            + "  border-right: 1px solid #243B5A;\n"
            + "}\n"
            + ".tab-dados td {\n"
            + "  font-size: 7.5pt;\n"
            + "  color: #1E293B;\n"
            + "  padding: 4px 5px;\n"
            + "  border-bottom: 1px solid #D9E2F0;\n"
            + "  border-right: 1px solid #EEF3FA;\n"
            + "  vertical-align: top;\n"
            + "}\n"
            + ".tab-dados tr.linha-total td {\n"
            + "  background-color: #E8EFF9;\n"
            + "  font-weight: bold;\n"
            + "  color: #14213D;\n"
            + "  border-top: 1.5px solid #243B5A;\n"
            + "}\n"
            + ".num { text-align: right; white-space: nowrap; }\n"
            + ".centro { text-align: center; }\n"
            + ".nota-rodape { font-size: 7.2pt; color: #334E73; background-color: #F4F7FC; border-left: 3px solid #243B5A; padding: 4px 7px; margin-top: 4px; }\n"
            + ".card-previsao-fin {\n"
            + "  width: 100%;\n"
            + "  border: 1px solid #DC2626;\n"
            + "  border-left: 4px solid #B91C1C;\n"
            + "  background-color: #FEF2F2;\n"
            + "  padding: 7px 9px;\n"
            + "  margin: 4px 0 8px 0;\n"
            + "}\n"
            + ".card-previsao-fin-titulo { font-size: 8.3pt; font-weight: bold; color: #991B1B; margin-bottom: 2px; }\n"
            + ".card-previsao-fin-texto { font-size: 7.9pt; color: #1E293B; }\n"
            + ".tag-cat {\n"
            + "  display: inline-block;\n"
            + "  font-size: 6.7pt;\n"
            + "  font-weight: bold;\n"
            + "  padding: 1px 4px;\n"
            + "  background-color: #E8EFF9;\n"
            + "  color: #14213D;\n"
            + "  border: 1px solid #B8C7E0;\n"
            + "}\n";
    }

    private void escreverCabecalho(StringBuilder sb, ResumoRelatorio r) {
        sb.append("<table class=\"cabecalho-doc\"><tr>\n");
        if (LOGO_DATA_URI != null) {
            sb.append("<td class=\"cabecalho-logo-cel\"><img src=\"").append(LOGO_DATA_URI)
              .append("\" alt=\"TrackCommerce\" class=\"logo-img\" /></td>\n");
        }
        sb.append("<td class=\"cabecalho-esq\">\n");
        sb.append("<div class=\"marca\">TrackCommerce — Visão Executiva de Infraestrutura</div>\n");
        sb.append("<h1>Relatório Mensal Consolidado de Servidores</h1>\n");
        sb.append("<div class=\"subtitulo\"><strong>Empresa:</strong> ").append(esc(r.empresa))
          .append(" | <strong>Servidores Monitorados:</strong> ").append(r.totalServidores).append(" ativo(s)</div>\n");
        sb.append("</td>\n");
        sb.append("<td class=\"cabecalho-dir\">\n");
        sb.append("<div><strong>Competência:</strong> ").append(esc(r.mesRotulo)).append("</div>\n");
        sb.append("<div><strong>Período:</strong> ").append(esc(r.periodoInicio)).append(" a ").append(esc(r.periodoFim)).append("</div>\n");
        sb.append("<div><strong>Emitido em:</strong> ").append(esc(r.emitidoEm)).append("</div>\n");
        sb.append("</td>\n");
        sb.append("</tr></table>\n");
    }

    private void escreverCabecalhoSecundario(StringBuilder sb, ResumoRelatorio r, String marca, String titulo) {
        sb.append("<table class=\"cabecalho-doc\"><tr>\n");
        if (LOGO_DATA_URI != null) {
            sb.append("<td class=\"cabecalho-logo-cel\"><img src=\"").append(LOGO_DATA_URI)
              .append("\" alt=\"TrackCommerce\" class=\"logo-img-sec\" /></td>\n");
        }
        sb.append("<td class=\"cabecalho-esq\">\n");
        sb.append("<div class=\"marca\">").append(esc(marca)).append("</div>\n");
        sb.append("<h1>").append(esc(titulo)).append("</h1>\n");
        sb.append("<div class=\"subtitulo\"><strong>Empresa:</strong> ").append(esc(r.empresa))
          .append(" | <strong>Ambiente:</strong> ").append(r.totalServidores).append(" servidor(es)</div>\n");
        sb.append("</td>\n");
        sb.append("<td class=\"cabecalho-dir\">\n");
        sb.append("<div><strong>Competência:</strong> ").append(esc(r.mesRotulo)).append("</div>\n");
        sb.append("<div><strong>Período:</strong> ").append(esc(r.periodoInicio)).append(" a ").append(esc(r.periodoFim)).append("</div>\n");
        sb.append("</td>\n");
        sb.append("</tr></table>\n");
    }

    private void escreverSecaoFarolFrota(StringBuilder sb, ResumoRelatorio r) {
        sb.append("<h2>1. Situação Geral dos Servidores (Farol de Saúde)</h2>\n");
        sb.append("<table class=\"bloco-farol\"><tr>\n");

        sb.append("<td class=\"farol-geral-cel\">\n");
        sb.append("<table class=\"semaforo-tabela\"><tr>\n");
        sb.append("<td><div class=\"luz").append("vermelho".equals(r.farolCor) ? " luz-vermelho" : "").append("\">&#160;</div></td>\n");
        sb.append("<td><div class=\"luz").append("amarelo".equals(r.farolCor) ? " luz-amarelo" : "").append("\">&#160;</div></td>\n");
        sb.append("<td><div class=\"luz").append("verde".equals(r.farolCor) ? " luz-verde" : "").append("\">&#160;</div></td>\n");
        sb.append("<td class=\"status-principal st-").append(esc(r.farolCor)).append("\">")
          .append(esc(r.farolStatus.toUpperCase(Locale.ROOT))).append("</td>\n");
        sb.append("</tr></table>\n");
        sb.append("<p class=\"texto-resumo\">").append(esc(r.farolResumo)).append("</p>\n");
        sb.append("<div class=\"frota-resumo-linha\"><strong>Resumo dos Servidores:</strong> ")
          .append("<span class=\"st-verde\">").append(r.servidoresEstaveis).append(" Estável(is)</span> | ")
          .append("<span class=\"st-amarelo\">").append(r.servidoresAtencao).append(" em Atenção</span> | ")
          .append("<span class=\"st-vermelho\">").append(r.servidoresCriticos).append(" Crítico(s)</span></div>\n");
        sb.append("</td>\n");

        sb.append("<td class=\"farol-comp-cel\">\n");
        sb.append("<table class=\"tab-mini-farois\">\n");
        for (int i = 0; i < r.componentes.size(); i++) {
            ResumoRelatorio.ComponenteStats cs = r.componentes.get(i);
            String trClass = (i == r.componentes.size() - 1) ? " class=\"ultima\"" : "";
            sb.append("<tr").append(trClass).append(">\n");
            sb.append("<td style=\"width: 14px;\"><div class=\"ponto\" style=\"background-color: ")
              .append(corStatusHex(cs.farolCor)).append(";\">&#160;</div></td>\n");
            sb.append("<td><strong>").append(esc(cs.nome)).append("</strong></td>\n");
            sb.append("<td class=\"st-").append(esc(cs.farolCor)).append("\" style=\"width: 58px;\">")
              .append(esc(cs.farolStatus)).append("</td>\n");
            sb.append("<td class=\"num\" style=\"width: 78px; color: #334E73;\">")
              .append(cs.total).append(" ocorrência(s)</td>\n");
            sb.append("</tr>\n");
        }
        sb.append("</table>\n");
        sb.append("</td>\n");
        sb.append("</tr></table>\n");
    }

    private void escreverSecaoKpis(StringBuilder sb, ResumoRelatorio r) {
        sb.append("<h2>2. Indicadores Operacionais Consolidados</h2>\n");
        sb.append("<table class=\"tab-kpis\"><tr>\n");

        sb.append("<td>\n");
        sb.append("<div class=\"kpi-label\">Disponibilidade Média</div>\n");
        sb.append("<div class=\"kpi-valor\">").append(fmt1(r.disponibilidadeMediaPct)).append("%</div>\n");
        sb.append("<div class=\"kpi-sub\">Percentual do mês em que os servidores ficaram no ar</div>\n");
        sb.append("</td>\n");

        sb.append("<td>\n");
        sb.append("<div class=\"kpi-label\">Tempo Fora do Ar</div>\n");
        sb.append("<div class=\"kpi-valor\">").append(esc(r.downtimeTotalTexto)).append("</div>\n");
        sb.append("<div class=\"kpi-sub\">").append(r.totalQuedasDowntime).append(" queda(s) em ")
          .append(r.servidoresComDowntime).append(" servidor(es)</div>\n");
        sb.append("</td>\n");

        sb.append("<td>\n");
        sb.append("<div class=\"kpi-label\">Total de Alertas</div>\n");
        sb.append("<div class=\"kpi-valor\">").append(r.totalAlertas).append("</div>\n");
        sb.append("<div class=\"kpi-sub\">").append(r.criticos).append(" críticos/quedas | ").append(r.avisos).append(" avisos</div>\n");
        sb.append("</td>\n");

        sb.append("<td class=\"ultima\">\n");
        sb.append("<div class=\"kpi-label\">Resolução e Tendência</div>\n");
        sb.append("<div class=\"kpi-valor\">").append(esc(r.tempoMedioNormalizacaoTexto)).append("</div>\n");
        sb.append("<div class=\"kpi-sub\">Tempo médio até normalizar | ")
          .append(fmt1(r.taxaResolucaoPct)).append("% resolvidos | Tendência: ")
          .append(esc(r.tendenciaTitulo)).append("</div>\n");
        sb.append("</td>\n");

        sb.append("</tr></table>\n");
        sb.append("<div class=\"nota-rodape\"><strong>Como ler:</strong>&#160;")
          .append("<strong>Resolução e Tendência:</strong>&#160;mostra quanto tempo, em média, os alertas encerrados levaram para voltar ao normal, ")
          .append("o percentual de ocorrências já fechadas e a variação de alertas entre a 1ª e a 2ª metade do mês (")
          .append(esc(r.tendenciaTexto)).append(").</div>\n");
    }

    private void escreverSecaoFinanceira(StringBuilder sb, ResumoRelatorio r) {
        ResumoRelatorio.FinanceiroEmpresa fin = r.financeiro;
        sb.append("<h2>3. Impacto Financeiro e Perdas por Indisponibilidade (US$)</h2>\n");
        sb.append("<table class=\"tab-kpis\"><tr>\n");

        sb.append("<td>\n");
        sb.append("<div class=\"kpi-label\">Custo Mensal dos Servidores</div>\n");
        sb.append("<div class=\"kpi-valor\">US$ ").append(fmt2(fin.custoMensalFrotaUsd)).append("</div>\n");
        sb.append("<div class=\"kpi-sub\">Valor mensal estimado em nuvem (").append(fin.instanciasApuradas).append(" servidor(es))</div>\n");
        sb.append("</td>\n");

        sb.append("<td>\n");
        sb.append("<div class=\"kpi-label\">Perda Estimada de Receita</div>\n");
        sb.append("<div class=\"kpi-valor\" style=\"color: ").append(fin.prejuizoDowntimeUsd > 0 ? "#b91c1c" : "#14213D")
          .append(";\">US$ ").append(fmt2(fin.prejuizoDowntimeUsd)).append("</div>\n");
        sb.append("<div class=\"kpi-sub\">Tempo fora do ar × conexões ativas × valor por conexão</div>\n");
        sb.append("</td>\n");

        sb.append("<td>\n");
        sb.append("<div class=\"kpi-label\">Custo Pago Fora do Ar</div>\n");
        sb.append("<div class=\"kpi-valor\">US$ ").append(fmt2(fin.custoInfraDowntimeUsd)).append("</div>\n");
        sb.append("<div class=\"kpi-sub\">Parcela da mensalidade paga enquanto o servidor ficou parado</div>\n");
        sb.append("</td>\n");

        sb.append("<td class=\"ultima\">\n");
        sb.append("<div class=\"kpi-label\">Impacto Financeiro Total</div>\n");
        sb.append("<div class=\"kpi-valor\" style=\"color: ").append(fin.impactoTotalUsd > 0 ? "#b91c1c" : "#15803d")
          .append(";\">US$ ").append(fmt2(fin.impactoTotalUsd)).append("</div>\n");
        sb.append("<div class=\"kpi-sub\">Equivalente a ").append(fmt1(fin.pctImpactoSobreCustoMensal)).append("% do custo mensal dos servidores</div>\n");
        sb.append("</td>\n");

        sb.append("</tr></table>\n");
        sb.append("<div class=\"nota-rodape\"><strong>Detalhamento financeiro:</strong>&#160;")
          .append("<strong>Custo Pago Fora do Ar:</strong>&#160;parcela da assinatura do servidor cobrada durante as quedas sem operação. ")
          .append("<strong>Perda Estimada de Receita:</strong>&#160;faturamento estimado deixado de gerar no período. ")
          .append(esc(fin.baseCalculoTexto)).append("</div>\n");
    }

    private void escreverSecaoWaffles(StringBuilder sb, ResumoRelatorio r) {
        sb.append("<h2>4. Proporção Visual dos Servidores (Grade de 100 Quadrados — Cada Quadrado = 1%)</h2>\n");
        sb.append("<table class=\"tab-waffles\"><tr>\n");

        sb.append("<td class=\"col-waffle\">\n");
        sb.append("<div class=\"waffle-titulo\">Distribuição de Alertas por Categoria</div>\n");
        sb.append("<div class=\"waffle-sub\">");
        sb.append(r.semAlertas
                ? "Nenhum alerta registrado na empresa no mês."
                : "Total de " + r.totalAlertas + " ocorrência(s) somando todos os servidores.");
        sb.append("</div>\n");
        escreverGradeWaffle(sb, r.waffleComponentes, true);
        sb.append("</td>\n");

        sb.append("<td class=\"col-espaco\">&#160;</td>\n");

        sb.append("<td class=\"col-waffle\">\n");
        sb.append("<div class=\"waffle-titulo\">Saúde do Tempo Total dos Servidores</div>\n");
        sb.append("<div class=\"waffle-sub\">Proporção das horas totais monitoradas no mês.</div>\n");
        escreverGradeWaffle(sb, r.waffleTempo, false);
        sb.append("</td>\n");

        sb.append("</tr></table>\n");
    }

    private void escreverGradeWaffle(StringBuilder sb, List<ResumoRelatorio.SegmentoWaffle> segmentos, boolean mostrarQtd) {
        List<String> cores100 = new ArrayList<>(100);
        for (ResumoRelatorio.SegmentoWaffle seg : segmentos) {
            for (int i = 0; i < seg.quadrados && cores100.size() < 100; i++) {
                cores100.add(seg.corHex);
            }
        }
        while (cores100.size() < 100) cores100.add("#e5e7eb");

        sb.append("<table class=\"waffle-layout\"><tr>\n");
        sb.append("<td class=\"waffle-grade-cel\">\n");
        sb.append("<table class=\"waffle-grid\">\n");
        for (int linha = 0; linha < 10; linha++) {
            sb.append("<tr>");
            for (int col = 0; col < 10; col++) {
                sb.append("<td style=\"background-color: ").append(cores100.get(linha * 10 + col)).append(";\">&#160;</td>");
            }
            sb.append("</tr>\n");
        }
        sb.append("</table>\n");
        sb.append("</td>\n");

        sb.append("<td class=\"waffle-legenda-cel\">\n");
        sb.append("<table class=\"legenda-tab\">\n");
        for (ResumoRelatorio.SegmentoWaffle seg : segmentos) {
            sb.append("<tr>\n");
            sb.append("<td style=\"width: 13px;\"><div class=\"legenda-cor\" style=\"background-color: ")
              .append(seg.corHex).append(";\">&#160;</div></td>\n");
            sb.append("<td>").append(esc(seg.nome));
            if (mostrarQtd && seg.quantidade != null && seg.quantidade > 0) {
                sb.append(" (").append(seg.quantidade).append(")");
            }
            sb.append("</td>\n");
            sb.append("<td class=\"legenda-pct\">").append(fmt1(seg.percentual)).append("%</td>\n");
            sb.append("</tr>\n");
        }
        sb.append("</table>\n");
        sb.append("</td>\n");
        sb.append("</tr></table>\n");
    }

    private void escreverTabelaTop5(StringBuilder sb, ResumoRelatorio r) {
        sb.append("<h2>5. Top 5 Servidores com Mais Alertas no Mês</h2>\n");
        if (r.top5Servidores == null || r.top5Servidores.isEmpty()) {
            sb.append("<p>Nenhum servidor encontrado para o ranking.</p>\n");
            return;
        }

        sb.append("<table class=\"tab-dados\">\n");
        sb.append("<thead><tr>\n");
        sb.append("<th class=\"centro\" style=\"width: 5%;\">#</th>\n");
        sb.append("<th style=\"width: 25%;\">Servidor</th>\n");
        sb.append("<th class=\"centro\" style=\"width: 10%;\">Situação</th>\n");
        sb.append("<th class=\"num\" style=\"width: 9%;\">Alertas</th>\n");
        sb.append("<th class=\"num\" style=\"width: 9%;\">Críticos</th>\n");
        sb.append("<th class=\"num\" style=\"width: 8%;\">Avisos</th>\n");
        sb.append("<th class=\"num\" style=\"width: 9%;\">Quedas</th>\n");
        sb.append("<th class=\"num\" style=\"width: 11%;\">Tempo Fora</th>\n");
        sb.append("<th class=\"num\" style=\"width: 14%;\">Impacto (US$)</th>\n");
        sb.append("</tr></thead>\n<tbody>\n");

        for (ResumoRelatorio.ServidorResumo srv : r.top5Servidores) {
            sb.append("<tr>\n");
            sb.append("<td class=\"centro\"><strong>").append(srv.posicaoRanking).append("º</strong></td>\n");
            sb.append("<td><strong>").append(esc(srv.nome)).append("</strong><br /><span style=\"color:#475569;font-size:6.9pt;\">")
              .append(esc(srv.identificador)).append("</span></td>\n");
            sb.append("<td class=\"centro st-").append(esc(srv.farolCor)).append("\">").append(esc(srv.farolStatus)).append("</td>\n");
            sb.append("<td class=\"num\"><strong>").append(srv.totalAlertas).append("</strong></td>\n");
            sb.append("<td class=\"num\">").append(srv.criticos).append("</td>\n");
            sb.append("<td class=\"num\">").append(srv.avisos).append("</td>\n");
            sb.append("<td class=\"num\">").append(srv.qtdDowntime).append("</td>\n");
            sb.append("<td class=\"num\">").append(esc(srv.downtimeTexto)).append("</td>\n");
            sb.append("<td class=\"num\">US$ ").append(fmt2(srv.impactoTotalUsd)).append("</td>\n");
            sb.append("</tr>\n");
        }
        sb.append("</tbody></table>\n");
        if (r.totalAlertas > 0) {
            sb.append("<div class=\"nota-rodape\">Os ").append(r.top5Servidores.size())
              .append(" servidores acima concentraram <strong>").append(fmt1(r.concentracaoTop5Pct))
              .append("%</strong> de todos os alertas registrados na empresa no mês.</div>\n");
        }
    }

    private void escreverTabelaFinanceiroServidores(StringBuilder sb, ResumoRelatorio r) {
        sb.append("<h2>6. Relação de Indisponibilidade e Impacto Financeiro por Servidor (US$)</h2>\n");
        sb.append("<table class=\"tab-dados\">\n");
        sb.append("<thead><tr>\n");
        sb.append("<th style=\"width: 23%;\">Servidor</th>\n");
        sb.append("<th class=\"num\" style=\"width: 11%;\">Custo Mês</th>\n");
        sb.append("<th class=\"num\" style=\"width: 11%;\">Tempo Fora</th>\n");
        sb.append("<th class=\"num\" style=\"width: 10%;\">Disp. (%)</th>\n");
        sb.append("<th class=\"num\" style=\"width: 11%;\">Conexões Méd.</th>\n");
        sb.append("<th class=\"num\" style=\"width: 11%;\">Perda Receita</th>\n");
        sb.append("<th class=\"num\" style=\"width: 11%;\">Pago Fora Ar</th>\n");
        sb.append("<th class=\"num\" style=\"width: 12%;\">Impacto Total</th>\n");
        sb.append("</tr></thead>\n<tbody>\n");

        int limite = Math.min(12, r.servidoresFinanceiro.size());
        for (int i = 0; i < limite; i++) {
            ResumoRelatorio.ServidorResumo s = r.servidoresFinanceiro.get(i);
            sb.append("<tr>\n");
            sb.append("<td><strong>").append(esc(s.nome)).append("</strong>");
            if (!"-".equals(s.specsResumo)) {
                sb.append("<br /><span style=\"color:#475569;font-size:6.8pt;\">").append(esc(s.specsResumo)).append("</span>");
            }
            sb.append("</td>\n");
            sb.append("<td class=\"num\">US$ ").append(fmt2(s.custoMensalUsd)).append("</td>\n");
            sb.append("<td class=\"num\">").append(esc(s.downtimeTexto)).append("</td>\n");
            sb.append("<td class=\"num\">").append(fmt1(s.disponibilidadePct)).append("%</td>\n");
            sb.append("<td class=\"num\">").append(s.avgEstablished > 0 ? fmt1(s.avgEstablished) : "-").append("</td>\n");
            sb.append("<td class=\"num\">US$ ").append(fmt2(s.prejuizoDowntimeUsd)).append("</td>\n");
            sb.append("<td class=\"num\">US$ ").append(fmt2(s.custoInfraDowntimeUsd)).append("</td>\n");
            sb.append("<td class=\"num\"><strong>US$ ").append(fmt2(s.impactoTotalUsd)).append("</strong></td>\n");
            sb.append("</tr>\n");
        }

        sb.append("<tr class=\"linha-total\">\n");
        sb.append("<td>TOTAL CONSOLIDADO DOS SERVIDORES (").append(r.totalServidores).append(")</td>\n");
        sb.append("<td class=\"num\">US$ ").append(fmt2(r.financeiro.custoMensalFrotaUsd)).append("</td>\n");
        sb.append("<td class=\"num\">").append(esc(r.downtimeTotalTexto)).append("</td>\n");
        sb.append("<td class=\"num\">").append(fmt1(r.disponibilidadeMediaPct)).append("%</td>\n");
        sb.append("<td class=\"num\">").append(r.financeiro.avgEstablishedFrota > 0 ? fmt1(r.financeiro.avgEstablishedFrota) : "-").append("</td>\n");
        sb.append("<td class=\"num\">US$ ").append(fmt2(r.financeiro.prejuizoDowntimeUsd)).append("</td>\n");
        sb.append("<td class=\"num\">US$ ").append(fmt2(r.financeiro.custoInfraDowntimeUsd)).append("</td>\n");
        sb.append("<td class=\"num\">US$ ").append(fmt2(r.financeiro.impactoTotalUsd)).append("</td>\n");
        sb.append("</tr>\n");
        sb.append("</tbody></table>\n");
        sb.append("<div class=\"nota-rodape\"><strong>Legenda:</strong>&#160;<strong>Conexões Méd.:</strong>&#160;média de conexões ativas simultâneas atendidas pelo servidor. ")
          .append("<strong>Pago Fora Ar:</strong>&#160;parcela do custo mensal do servidor paga durante os minutos em que esteve indisponível.");
        if (r.servidoresFinanceiro.size() > limite) {
            sb.append(" Exibindo os ").append(limite)
              .append(" servidores de maior impacto/custo; o total consolidado considera todos os ")
              .append(r.totalServidores).append(" servidores da empresa.");
        }
        sb.append("</div>\n");
    }

    private void escreverSecaoSintese(StringBuilder sb, ResumoRelatorio r) {
        sb.append("<h2>7. Síntese Executiva e Ações Recomendadas</h2>\n");
        sb.append("<table class=\"tab-sintese\"><tr>\n");

        sb.append("<td>\n");
        sb.append("<div class=\"sintese-titulo\">Principais Destaques do Mês</div>\n");
        sb.append("<ul class=\"lista-simples\">\n");
        for (String d : r.destaques) sb.append("<li>").append(esc(d)).append("</li>\n");
        sb.append("</ul>\n");
        sb.append("</td>\n");

        sb.append("<td class=\"dir\">\n");
        sb.append("<div class=\"sintese-titulo\">Ações Recomendadas para o Gestor</div>\n");
        sb.append("<ul class=\"lista-simples\">\n");
        for (String rec : r.recomendacoes) sb.append("<li>").append(esc(rec)).append("</li>\n");
        sb.append("</ul>\n");
        sb.append("</td>\n");

        sb.append("</tr></table>\n");
    }

    private void escreverSecaoPrevisibilidade(StringBuilder sb, ResumoRelatorio r) {
        sb.append("<h2>8. Padrões Mensais Detectados e Previsibilidade</h2>\n");

        if (r.previsaoFinanceiraProximoMes != null && r.previsaoFinanceiraProximoMes.possuiPrevisao) {
            sb.append("<div class=\"card-previsao-fin\">\n");
            sb.append("<div class=\"card-previsao-fin-titulo\">Projeção de Impacto Financeiro para o Próximo Mês</div>\n");
            sb.append("<div class=\"card-previsao-fin-texto\">")
              .append(esc(r.previsaoFinanceiraProximoMes.mensagem))
              .append("</div>\n");
            sb.append("</div>\n");
        }

        if (r.padroesPrevisibilidade == null || r.padroesPrevisibilidade.isEmpty()) {
            sb.append("<p style=\"color: #334E73; margin-top: 4px;\">Nenhum padrão recorrente de risco ou tendência crítica foi identificado no mês.</p>\n");
            return;
        }

        sb.append("<table class=\"tab-dados\">\n");
        sb.append("<thead><tr>\n");
        sb.append("<th style=\"width: 12%;\">Categoria</th>\n");
        sb.append("<th style=\"width: 24%;\">Padrão / Previsão</th>\n");
        sb.append("<th style=\"width: 17%;\">Período Crítico</th>\n");
        sb.append("<th style=\"width: 13%;\">Alvo</th>\n");
        sb.append("<th style=\"width: 34%;\">Evidência e Impacto</th>\n");
        sb.append("</tr></thead>\n<tbody>\n");

        for (ResumoRelatorio.PadraoPrevisibilidade p : r.padroesPrevisibilidade) {
            sb.append("<tr>\n");
            sb.append("<td><span class=\"tag-cat\">").append(esc(p.categoria)).append("</span></td>\n");
            sb.append("<td class=\"st-").append(esc(p.severidade)).append("\">").append(esc(p.titulo)).append("</td>\n");
            sb.append("<td>").append(esc(p.periodoCritico)).append("</td>\n");
            sb.append("<td>").append(esc(p.instanciaAlvo)).append("</td>\n");
            sb.append("<td>").append(esc(p.descricao)).append("</td>\n");
            sb.append("</tr>\n");
        }
        sb.append("</tbody></table>\n");
    }

    private void escreverTabelaPadroesInstancias(StringBuilder sb, ResumoRelatorio r) {
        sb.append("<h2>9. Perfil de Alertas e Comportamento por Servidor</h2>\n");
        if (r.padroesPorInstancia == null || r.padroesPorInstancia.isEmpty()) {
            sb.append("<p style=\"color: #334E73; margin-top: 4px;\">Sem dados de perfil por servidor para o período.</p>\n");
            return;
        }

        sb.append("<table class=\"tab-dados\">\n");
        sb.append("<thead><tr>\n");
        sb.append("<th style=\"width: 21%;\">Servidor</th>\n");
        sb.append("<th style=\"width: 18%;\">Alerta Mais Comum</th>\n");
        sb.append("<th style=\"width: 16%;\">Período Mais Comum</th>\n");
        sb.append("<th class=\"num\" style=\"width: 8%;\">Noite</th>\n");
        sb.append("<th class=\"num\" style=\"width: 8%;\">FDS</th>\n");
        sb.append("<th class=\"num\" style=\"width: 9%;\">Feriados</th>\n");
        sb.append("<th class=\"num\" style=\"width: 9%;\">Pós-Rede</th>\n");
        sb.append("<th class=\"num\" style=\"width: 11%;\">Queda Madrug.</th>\n");
        sb.append("</tr></thead>\n<tbody>\n");

        for (ResumoRelatorio.PadroesInstancia pi : r.padroesPorInstancia) {
            String quedaMadTxt = pi.reducaoEstablishedMadrugadaPct > 0
                    ? "-" + fmt1(pi.reducaoEstablishedMadrugadaPct) + "%"
                    : "-";
            sb.append("<tr>\n");
            sb.append("<td><strong>").append(esc(pi.servidor)).append("</strong></td>\n");
            sb.append("<td>").append(esc(pi.alertaMaisComum)).append("</td>\n");
            sb.append("<td>").append(esc(pi.periodoMaisComum)).append("</td>\n");
            sb.append("<td class=\"num\">").append(pi.alertasNoite).append("</td>\n");
            sb.append("<td class=\"num\">").append(pi.alertasFds).append("</td>\n");
            sb.append("<td class=\"num\">").append(pi.alertasFeriados).append("</td>\n");
            sb.append("<td class=\"num\">").append(pi.downtimesPosRede).append("</td>\n");
            sb.append("<td class=\"num\">").append(quedaMadTxt).append("</td>\n");
            sb.append("</tr>\n");
        }
        sb.append("</tbody></table>\n");
        sb.append("<div class=\"nota-rodape\"><strong>Legenda:</strong>&#160;<strong>Pós-Rede:</strong>&#160;quedas ocorridas até 30 min após alerta de rede. ")
          .append("<strong>Queda Madrug.:</strong>&#160;redução média de conexões ESTABLISHED entre 00h e 06h em comparação ao restante do dia.</div>\n");
    }

    private void escreverTabelaComponentes(StringBuilder sb, ResumoRelatorio r) {
        sb.append("<h2>10. Resumo Consolidado por Componente (Todos os Servidores)</h2>\n");
        sb.append("<table class=\"tab-dados\">\n");
        sb.append("<thead><tr>\n");
        sb.append("<th>Categoria</th>\n");
        sb.append("<th class=\"centro\">Situação</th>\n");
        sb.append("<th class=\"num\">Total</th>\n");
        sb.append("<th class=\"num\">Críticos</th>\n");
        sb.append("<th class=\"num\">Avisos</th>\n");
        sb.append("<th class=\"num\">Em Aberto</th>\n");
        sb.append("<th class=\"num\">Repetidos</th>\n");
        sb.append("<th class=\"num\">Maior Duração</th>\n");
        sb.append("</tr></thead>\n<tbody>\n");

        for (ResumoRelatorio.ComponenteStats cs : r.componentes) {
            sb.append("<tr>\n");
            sb.append("<td><strong>").append(esc(cs.nome)).append("</strong></td>\n");
            sb.append("<td class=\"centro st-").append(esc(cs.farolCor)).append("\">").append(esc(cs.farolStatus)).append("</td>\n");
            sb.append("<td class=\"num\">").append(cs.total).append("</td>\n");
            sb.append("<td class=\"num\">").append(cs.criticos).append("</td>\n");
            sb.append("<td class=\"num\">").append(cs.avisos).append("</td>\n");
            sb.append("<td class=\"num\">").append(cs.abertos).append("</td>\n");
            sb.append("<td class=\"num\">").append(cs.reincidentes).append("</td>\n");
            sb.append("<td class=\"num\">").append(esc(cs.maiorDuracaoTexto)).append("</td>\n");
            sb.append("</tr>\n");
        }
        sb.append("</tbody></table>\n");
    }

    private void escreverTabelaIncidentes(StringBuilder sb, ResumoRelatorio r) {
        sb.append("<h2>11. Principais Quedas e Alertas Críticos do Mês</h2>\n");
        if (r.incidentes.isEmpty()) {
            sb.append("<p style=\"color: #334E73; margin-top: 6px;\">Nenhum incidente registrado nos servidores durante o mês.</p>\n");
            return;
        }

        sb.append("<table class=\"tab-dados\">\n");
        sb.append("<thead><tr>\n");
        sb.append("<th style=\"width: 16%;\">Início</th>\n");
        sb.append("<th style=\"width: 19%;\">Servidor</th>\n");
        sb.append("<th style=\"width: 18%;\">Componente</th>\n");
        sb.append("<th style=\"width: 21%;\">Ocorrência</th>\n");
        sb.append("<th class=\"centro\" style=\"width: 9%;\">Nível</th>\n");
        sb.append("<th class=\"num\" style=\"width: 9%;\">Duração</th>\n");
        sb.append("<th class=\"centro\" style=\"width: 8%;\">Status</th>\n");
        sb.append("</tr></thead>\n<tbody>\n");

        for (ResumoRelatorio.IncidenteResumo inc : r.incidentes) {
            String classeSev = inc.ehDowntime ? "st-roxo"
                    : ("Crítico".equals(inc.severidade) ? "st-vermelho" : "st-amarelo");
            sb.append("<tr>\n");
            sb.append("<td>").append(esc(inc.dataInicio)).append("</td>\n");
            sb.append("<td><strong>").append(esc(inc.servidor)).append("</strong></td>\n");
            sb.append("<td>").append(esc(inc.componente)).append("</td>\n");
            sb.append("<td>").append(esc(inc.tipo)).append("</td>\n");
            sb.append("<td class=\"centro ").append(classeSev).append("\">").append(esc(inc.severidade)).append("</td>\n");
            sb.append("<td class=\"num\">").append(esc(inc.duracaoTexto)).append("</td>\n");
            sb.append("<td class=\"centro\">").append(esc(inc.status)).append("</td>\n");
            sb.append("</tr>\n");
        }
        sb.append("</tbody></table>\n");

        if (r.totalAlertas > r.incidentes.size()) {
            sb.append("<div class=\"nota-rodape\">Exibindo os ").append(r.incidentes.size())
              .append(" principais incidentes (priorizando quedas e alertas críticos) de um total de ")
              .append(r.totalAlertas).append(" registros no mês.</div>\n");
        }
    }

    private static String corStatusHex(String farolCor) {
        if ("vermelho".equals(farolCor)) return "#b91c1c";
        if ("amarelo".equals(farolCor)) return "#b45309";
        return "#15803d";
    }

    private static String fmt1(double valor) { return String.format(Locale.forLanguageTag("pt-BR"), "%.1f", valor); }
    private static String fmt2(double valor) { return String.format(Locale.forLanguageTag("pt-BR"), "%.2f", valor); }

    private static String esc(String texto) {
        if (texto == null) return "";
        return texto
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}