package school.sptech.relatorio.service;

import school.sptech.relatorio.model.ResumoRelatorio;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Monta o documento XHTML 1.0 + CSS 2.1 limpo e corporativo para o relatório mensal
 * consolidado de todos os servidores da empresa (focado no Gestor de Infraestrutura/TI).
 */
public class HtmlRelatorioBuilder {

    public String construirXhtml(ResumoRelatorio r) {
        StringBuilder sb = new StringBuilder(16000);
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

        // ==================== PÁGINA 1: VISÃO EXECUTIVA DA FROTA (GESTOR) ====================
        escreverCabecalho(sb, r);
        escreverSecaoFarolFrota(sb, r);
        escreverSecaoKpis(sb, r);
        escreverSecaoFinanceira(sb, r);
        escreverSecaoWaffles(sb, r);

        // ==================== PÁGINA 2: TOP 5, FINANCEIRO POR SERVIDOR E SÍNTESE ====================
        sb.append("<div class=\"quebra-pagina\">\n");
        escreverCabecalhoSecundario(sb, r, "Análise da Frota e Impacto Financeiro", "Ranking de Servidores e Custos de Downtime");
        escreverTabelaTop5(sb, r);
        escreverTabelaFinanceiroServidores(sb, r);
        escreverSecaoSintese(sb, r);
        sb.append("</div>\n");

        // ==================== PÁGINA 3: ANEXO OPERACIONAL ====================
        sb.append("<div class=\"quebra-pagina\">\n");
        escreverCabecalhoSecundario(sb, r, "Anexo Operacional — Frota Completa", "Componentes e Principais Incidentes do Mês");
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
            + "  margin: 14mm 14mm 16mm 14mm;\n"
            + "  @bottom-left {\n"
            + "    content: \"TrackCommerce — Relatório Mensal Consolidado de Infraestrutura\";\n"
            + "    font-family: Arial, Helvetica, sans-serif;\n"
            + "    font-size: 8pt;\n"
            + "    color: #6b7280;\n"
            + "  }\n"
            + "  @bottom-right {\n"
            + "    content: \"Página \" counter(page) \" de \" counter(pages);\n"
            + "    font-family: Arial, Helvetica, sans-serif;\n"
            + "    font-size: 8pt;\n"
            + "    color: #6b7280;\n"
            + "  }\n"
            + "}\n"
            + "body {\n"
            + "  font-family: Arial, Helvetica, sans-serif;\n"
            + "  font-size: 9pt;\n"
            + "  line-height: 1.38;\n"
            + "  color: #1f2937;\n"
            + "  background-color: #ffffff;\n"
            + "  margin: 0;\n"
            + "  padding: 0;\n"
            + "}\n"
            + "table { border-collapse: collapse; }\n"
            + "h1 { font-size: 13.5pt; font-weight: bold; margin: 0 0 2px 0; color: #111827; }\n"
            + "h2 {\n"
            + "  font-size: 9.2pt;\n"
            + "  font-weight: bold;\n"
            + "  text-transform: uppercase;\n"
            + "  letter-spacing: 0.4px;\n"
            + "  color: #111827;\n"
            + "  border-bottom: 1px solid #d1d5db;\n"
            + "  padding-bottom: 3px;\n"
            + "  margin: 12px 0 7px 0;\n"
            + "}\n"
            + "p { margin: 0 0 5px 0; }\n"
            + ".cabecalho-doc {\n"
            + "  width: 100%;\n"
            + "  border-bottom: 2px solid #1f2937;\n"
            + "  padding-bottom: 7px;\n"
            + "  margin-bottom: 8px;\n"
            + "}\n"
            + ".cabecalho-esq { vertical-align: top; width: 64%; }\n"
            + ".cabecalho-dir { vertical-align: top; width: 36%; text-align: right; font-size: 8.2pt; color: #4b5563; }\n"
            + ".marca { font-size: 8pt; font-weight: bold; color: #4b5563; text-transform: uppercase; letter-spacing: 0.8px; margin-bottom: 2px; }\n"
            + ".subtitulo { font-size: 8.4pt; color: #4b5563; margin-top: 2px; }\n"
            + ".bloco-farol { width: 100%; border: 1px solid #d1d5db; margin-top: 4px; }\n"
            + ".farol-geral-cel { width: 45%; padding: 9px 10px; vertical-align: top; border-right: 1px solid #d1d5db; }\n"
            + ".farol-comp-cel { width: 55%; padding: 6px 10px; vertical-align: top; }\n"
            + ".semaforo-tabela { margin-bottom: 5px; }\n"
            + ".semaforo-tabela td { padding-right: 5px; vertical-align: middle; }\n"
            + ".luz { width: 12px; height: 12px; border-radius: 6px; border: 1px solid #9ca3af; background-color: #e5e7eb; font-size: 1px; line-height: 1px; }\n"
            + ".luz-verde { background-color: #15803d; border-color: #15803d; }\n"
            + ".luz-amarelo { background-color: #b45309; border-color: #b45309; }\n"
            + ".luz-vermelho { background-color: #b91c1c; border-color: #b91c1c; }\n"
            + ".status-principal { font-size: 11.5pt; font-weight: bold; color: #111827; padding-left: 4px; }\n"
            + ".texto-resumo { font-size: 8.2pt; color: #374151; }\n"
            + ".frota-resumo-linha { font-size: 8pt; color: #4b5563; margin-top: 7px; padding-top: 6px; border-top: 1px solid #e5e7eb; }\n"
            + ".tab-mini-farois { width: 100%; }\n"
            + ".tab-mini-farois td { padding: 3px 4px; font-size: 8.1pt; border-bottom: 1px solid #f3f4f6; }\n"
            + ".tab-mini-farois tr.ultima td { border-bottom: none; }\n"
            + ".ponto { width: 9px; height: 9px; border-radius: 5px; font-size: 1px; line-height: 1px; }\n"
            + ".st-verde { color: #15803d; font-weight: bold; }\n"
            + ".st-amarelo { color: #b45309; font-weight: bold; }\n"
            + ".st-vermelho { color: #b91c1c; font-weight: bold; }\n"
            + ".st-roxo { color: #6b21a8; font-weight: bold; }\n"
            + ".tab-kpis { width: 100%; border: 1px solid #d1d5db; }\n"
            + ".tab-kpis td { width: 25%; padding: 7px 8px; border-right: 1px solid #d1d5db; vertical-align: top; }\n"
            + ".tab-kpis td.ultima { border-right: none; }\n"
            + ".kpi-label { font-size: 7.3pt; color: #6b7280; text-transform: uppercase; }\n"
            + ".kpi-valor { font-size: 12pt; font-weight: bold; color: #111827; margin: 2px 0; }\n"
            + ".kpi-sub { font-size: 7.4pt; color: #4b5563; }\n"
            + ".tab-waffles { width: 100%; margin-top: 2px; }\n"
            + ".tab-waffles td.col-waffle { width: 49%; vertical-align: top; border: 1px solid #d1d5db; padding: 8px 9px; }\n"
            + ".tab-waffles td.col-espaco { width: 2%; }\n"
            + ".waffle-titulo { font-size: 8.4pt; font-weight: bold; color: #111827; margin-bottom: 2px; }\n"
            + ".waffle-sub { font-size: 7.4pt; color: #6b7280; margin-bottom: 6px; }\n"
            + ".waffle-layout { width: 100%; }\n"
            + ".waffle-grade-cel { width: 124px; vertical-align: top; }\n"
            + ".waffle-legenda-cel { vertical-align: top; padding-left: 8px; }\n"
            + ".waffle-grid { border-collapse: collapse; }\n"
            + ".waffle-grid td { width: 10px; height: 10px; border: 1.5px solid #ffffff; font-size: 1px; line-height: 1px; padding: 0; }\n"
            + ".legenda-tab { width: 100%; }\n"
            + ".legenda-tab td { padding: 2px 2px; font-size: 7.6pt; vertical-align: middle; }\n"
            + ".legenda-cor { width: 9px; height: 9px; font-size: 1px; line-height: 1px; }\n"
            + ".legenda-pct { text-align: right; font-weight: bold; color: #111827; white-space: nowrap; }\n"
            + ".tab-sintese { width: 100%; }\n"
            + ".tab-sintese td { width: 50%; vertical-align: top; padding-right: 10px; }\n"
            + ".tab-sintese td.dir { padding-right: 0; padding-left: 10px; border-left: 1px solid #e5e7eb; }\n"
            + ".lista-simples { margin: 3px 0 0 0; padding-left: 14px; }\n"
            + ".lista-simples li { margin-bottom: 4px; font-size: 8.2pt; color: #374151; }\n"
            + ".quebra-pagina { page-break-before: always; }\n"
            + ".tab-dados { width: 100%; border: 1px solid #d1d5db; margin-top: 4px; }\n"
            + ".tab-dados th {\n"
            + "  background-color: #f3f4f6;\n"
            + "  color: #111827;\n"
            + "  font-size: 7.5pt;\n"
            + "  font-weight: bold;\n"
            + "  text-align: left;\n"
            + "  padding: 5px 5px;\n"
            + "  border-bottom: 1px solid #9ca3af;\n"
            + "  border-right: 1px solid #e5e7eb;\n"
            + "}\n"
            + ".tab-dados td {\n"
            + "  font-size: 7.6pt;\n"
            + "  color: #374151;\n"
            + "  padding: 4px 5px;\n"
            + "  border-bottom: 1px solid #e5e7eb;\n"
            + "  border-right: 1px solid #f3f4f6;\n"
            + "  vertical-align: top;\n"
            + "}\n"
            + ".tab-dados tr.linha-total td {\n"
            + "  background-color: #f9fafb;\n"
            + "  font-weight: bold;\n"
            + "  color: #111827;\n"
            + "  border-top: 1px solid #9ca3af;\n"
            + "}\n"
            + ".num { text-align: right; white-space: nowrap; }\n"
            + ".centro { text-align: center; }\n"
            + ".nota-rodape { font-size: 7.4pt; color: #6b7280; margin-top: 5px; }\n";
    }

    private void escreverCabecalho(StringBuilder sb, ResumoRelatorio r) {
        sb.append("<table class=\"cabecalho-doc\"><tr>\n");
        sb.append("<td class=\"cabecalho-esq\">\n");
        sb.append("<div class=\"marca\">TrackCommerce — Visão Executiva da Frota</div>\n");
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
        sb.append("<td class=\"cabecalho-esq\">\n");
        sb.append("<div class=\"marca\">").append(esc(marca)).append("</div>\n");
        sb.append("<h1>").append(esc(titulo)).append("</h1>\n");
        sb.append("<div class=\"subtitulo\"><strong>Empresa:</strong> ").append(esc(r.empresa))
          .append(" | <strong>Frota:</strong> ").append(r.totalServidores).append(" servidor(es)</div>\n");
        sb.append("</td>\n");
        sb.append("<td class=\"cabecalho-dir\">\n");
        sb.append("<div><strong>Competência:</strong> ").append(esc(r.mesRotulo)).append("</div>\n");
        sb.append("<div><strong>Período:</strong> ").append(esc(r.periodoInicio)).append(" a ").append(esc(r.periodoFim)).append("</div>\n");
        sb.append("</td>\n");
        sb.append("</tr></table>\n");
    }

    private void escreverSecaoFarolFrota(StringBuilder sb, ResumoRelatorio r) {
        sb.append("<h2>1. Situação Geral da Frota (Farol de Saúde)</h2>\n");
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
        sb.append("<div class=\"frota-resumo-linha\"><strong>Distribuição dos Servidores:</strong> ")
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
            sb.append("<td class=\"num\" style=\"width: 78px; color: #4b5563;\">")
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
        sb.append("<div class=\"kpi-sub\">Média da frota no mês</div>\n");
        sb.append("</td>\n");

        sb.append("<td>\n");
        sb.append("<div class=\"kpi-label\">Downtime Acumulado</div>\n");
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
        sb.append("<div class=\"kpi-label\">Normalização / Tendência</div>\n");
        sb.append("<div class=\"kpi-valor\">").append(esc(r.tempoMedioNormalizacaoTexto)).append("</div>\n");
        sb.append("<div class=\"kpi-sub\">Resolução: ").append(fmt1(r.taxaResolucaoPct)).append("% | ")
          .append(esc(r.tendenciaTitulo)).append("</div>\n");
        sb.append("</td>\n");

        sb.append("</tr></table>\n");
    }

    private void escreverSecaoFinanceira(StringBuilder sb, ResumoRelatorio r) {
        ResumoRelatorio.FinanceiroEmpresa fin = r.financeiro;
        sb.append("<h2>3. Impacto Financeiro e Perdas por Downtime (US$ — Base pricing.py)</h2>\n");
        sb.append("<table class=\"tab-kpis\"><tr>\n");

        sb.append("<td>\n");
        sb.append("<div class=\"kpi-label\">Custo Mensal da Frota</div>\n");
        sb.append("<div class=\"kpi-valor\">US$ ").append(fmt2(fin.custoMensalFrotaUsd)).append("</div>\n");
        sb.append("<div class=\"kpi-sub\">Infraestrutura EC2 estimada (").append(fin.instanciasApuradas).append(" srv)</div>\n");
        sb.append("</td>\n");

        sb.append("<td>\n");
        sb.append("<div class=\"kpi-label\">Perda Estimada de Receita</div>\n");
        sb.append("<div class=\"kpi-valor\" style=\"color: ").append(fin.prejuizoDowntimeUsd > 0 ? "#b91c1c" : "#111827")
          .append(";\">US$ ").append(fmt2(fin.prejuizoDowntimeUsd)).append("</div>\n");
        sb.append("<div class=\"kpi-sub\">Downtime x conexões x valor/req</div>\n");
        sb.append("</td>\n");

        sb.append("<td>\n");
        sb.append("<div class=\"kpi-label\">Infra Ociosa no Downtime</div>\n");
        sb.append("<div class=\"kpi-valor\">US$ ").append(fmt2(fin.custoInfraDowntimeUsd)).append("</div>\n");
        sb.append("<div class=\"kpi-sub\">Custo EC2 pago fora do ar</div>\n");
        sb.append("</td>\n");

        sb.append("<td class=\"ultima\">\n");
        sb.append("<div class=\"kpi-label\">Impacto Financeiro Total</div>\n");
        sb.append("<div class=\"kpi-valor\" style=\"color: ").append(fin.impactoTotalUsd > 0 ? "#b91c1c" : "#15803d")
          .append(";\">US$ ").append(fmt2(fin.impactoTotalUsd)).append("</div>\n");
        sb.append("<div class=\"kpi-sub\">").append(fmt1(fin.pctImpactoSobreCustoMensal)).append("% do custo mensal da frota</div>\n");
        sb.append("</td>\n");

        sb.append("</tr></table>\n");
        sb.append("<div class=\"nota-rodape\">").append(esc(fin.baseCalculoTexto)).append("</div>\n");
    }

    private void escreverSecaoWaffles(StringBuilder sb, ResumoRelatorio r) {
        sb.append("<h2>4. Proporção Visual da Frota (Grade de 100 Quadrados — Cada Quadrado = 1%)</h2>\n");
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
        sb.append("<div class=\"waffle-titulo\">Saúde do Tempo Agregado da Frota</div>\n");
        sb.append("<div class=\"waffle-sub\">Proporção das horas totais dos servidores no mês.</div>\n");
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
        sb.append("<h2>5. Top 5 Instâncias com Mais Alertas Totalizados</h2>\n");
        if (r.top5Servidores == null || r.top5Servidores.isEmpty()) {
            sb.append("<p>Nenhuma instância encontrada para o ranking.</p>\n");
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
        sb.append("<th class=\"num\" style=\"width: 11%;\">Downtime</th>\n");
        sb.append("<th class=\"num\" style=\"width: 14%;\">Impacto (US$)</th>\n");
        sb.append("</tr></thead>\n<tbody>\n");

        for (ResumoRelatorio.ServidorResumo srv : r.top5Servidores) {
            sb.append("<tr>\n");
            sb.append("<td class=\"centro\"><strong>").append(srv.posicaoRanking).append("º</strong></td>\n");
            sb.append("<td><strong>").append(esc(srv.nome)).append("</strong><br /><span style=\"color:#6b7280;font-size:7pt;\">")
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
            sb.append("<div class=\"nota-rodape\">As ").append(r.top5Servidores.size())
              .append(" instâncias acima concentraram <strong>").append(fmt1(r.concentracaoTop5Pct))
              .append("%</strong> de todos os alertas registrados na empresa no mês.</div>\n");
        }
    }

    private void escreverTabelaFinanceiroServidores(StringBuilder sb, ResumoRelatorio r) {
        sb.append("<h2>6. Relação de Downtime e Impacto Financeiro por Servidor (US$)</h2>\n");
        sb.append("<table class=\"tab-dados\">\n");
        sb.append("<thead><tr>\n");
        sb.append("<th style=\"width: 24%;\">Servidor</th>\n");
        sb.append("<th class=\"num\" style=\"width: 12%;\">Custo Mês</th>\n");
        sb.append("<th class=\"num\" style=\"width: 11%;\">Downtime</th>\n");
        sb.append("<th class=\"num\" style=\"width: 11%;\">Disp. (%)</th>\n");
        sb.append("<th class=\"num\" style=\"width: 10%;\">Conex. Méd.</th>\n");
        sb.append("<th class=\"num\" style=\"width: 11%;\">Perda Rec.</th>\n");
        sb.append("<th class=\"num\" style=\"width: 10%;\">Infra Ociosa</th>\n");
        sb.append("<th class=\"num\" style=\"width: 11%;\">Impacto Total</th>\n");
        sb.append("</tr></thead>\n<tbody>\n");

        int limite = Math.min(12, r.servidoresFinanceiro.size());
        for (int i = 0; i < limite; i++) {
            ResumoRelatorio.ServidorResumo s = r.servidoresFinanceiro.get(i);
            sb.append("<tr>\n");
            sb.append("<td><strong>").append(esc(s.nome)).append("</strong>");
            if (!"-".equals(s.specsResumo)) {
                sb.append("<br /><span style=\"color:#6b7280;font-size:6.9pt;\">").append(esc(s.specsResumo)).append("</span>");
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
        sb.append("<td>TOTAL CONSOLIDADO DA FROTA (").append(r.totalServidores).append(" servidores)</td>\n");
        sb.append("<td class=\"num\">US$ ").append(fmt2(r.financeiro.custoMensalFrotaUsd)).append("</td>\n");
        sb.append("<td class=\"num\">").append(esc(r.downtimeTotalTexto)).append("</td>\n");
        sb.append("<td class=\"num\">").append(fmt1(r.disponibilidadeMediaPct)).append("%</td>\n");
        sb.append("<td class=\"num\">").append(r.financeiro.avgEstablishedFrota > 0 ? fmt1(r.financeiro.avgEstablishedFrota) : "-").append("</td>\n");
        sb.append("<td class=\"num\">US$ ").append(fmt2(r.financeiro.prejuizoDowntimeUsd)).append("</td>\n");
        sb.append("<td class=\"num\">US$ ").append(fmt2(r.financeiro.custoInfraDowntimeUsd)).append("</td>\n");
        sb.append("<td class=\"num\">US$ ").append(fmt2(r.financeiro.impactoTotalUsd)).append("</td>\n");
        sb.append("</tr>\n");
        sb.append("</tbody></table>\n");
        if (r.servidoresFinanceiro.size() > limite) {
            sb.append("<div class=\"nota-rodape\">Exibindo os ").append(limite)
              .append(" servidores de maior impacto/custo; o total consolidado considera todos os ")
              .append(r.totalServidores).append(" servidores da empresa.</div>\n");
        }
    }

    private void escreverSecaoSintese(StringBuilder sb, ResumoRelatorio r) {
        sb.append("<h2>7. Síntese Executiva e Ações Recomendadas</h2>\n");
        sb.append("<table class=\"tab-sintese\"><tr>\n");

        sb.append("<td>\n");
        sb.append("<p><strong>Principais Destaques do Mês</strong></p>\n");
        sb.append("<ul class=\"lista-simples\">\n");
        for (String d : r.destaques) sb.append("<li>").append(esc(d)).append("</li>\n");
        sb.append("</ul>\n");
        sb.append("</td>\n");

        sb.append("<td class=\"dir\">\n");
        sb.append("<p><strong>Ações Recomendadas para Gestão</strong></p>\n");
        sb.append("<ul class=\"lista-simples\">\n");
        for (String rec : r.recomendacoes) sb.append("<li>").append(esc(rec)).append("</li>\n");
        sb.append("</ul>\n");
        sb.append("</td>\n");

        sb.append("</tr></table>\n");
    }

    private void escreverTabelaComponentes(StringBuilder sb, ResumoRelatorio r) {
        sb.append("<h2>8. Resumo Consolidado por Componente (Frota Completa)</h2>\n");
        sb.append("<table class=\"tab-dados\">\n");
        sb.append("<thead><tr>\n");
        sb.append("<th>Categoria</th>\n");
        sb.append("<th class=\"centro\">Situação</th>\n");
        sb.append("<th class=\"num\">Total</th>\n");
        sb.append("<th class=\"num\">Críticos</th>\n");
        sb.append("<th class=\"num\">Avisos</th>\n");
        sb.append("<th class=\"num\">Pendentes</th>\n");
        sb.append("<th class=\"num\">Reincidentes</th>\n");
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
        sb.append("<h2>9. Principais Incidentes de Downtime e Críticos no Mês</h2>\n");
        if (r.incidentes.isEmpty()) {
            sb.append("<p style=\"color: #4b5563; margin-top: 6px;\">Nenhum incidente registrado na frota durante o mês.</p>\n");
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
              .append(" principais incidentes (priorizando downtime e críticos) de um total de ")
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
