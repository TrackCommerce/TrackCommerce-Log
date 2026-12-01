package school.sptech.relatorio.service;

import school.sptech.relatorio.model.ResumoRelatorio;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Monta o documento XHTML 1.0 + CSS 2.1 limpo e objetivo para conversão via OpenHTMLtoPDF.
 * Layout editorial tradicional: fundo branco, linhas finas cinzas, sem caixas escuras ou
 * enfeites excessivos, mantendo a separação entre visão executiva (Página 1 - Gestor)
 * e anexo operacional (Página 2 - Analista).
 */
public class HtmlRelatorioBuilder {

    public String construirXhtml(ResumoRelatorio r) {
        StringBuilder sb = new StringBuilder(12000);
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        sb.append("<!DOCTYPE html PUBLIC \"-//W3C//DTD XHTML 1.0 Strict//EN\" ")
          .append("\"http://www.w3.org/TR/xhtml1/DTD/xhtml1-strict.dtd\">\n");
        sb.append("<html xmlns=\"http://www.w3.org/1999/xhtml\" lang=\"pt-BR\">\n");
        sb.append("<head>\n");
        sb.append("<meta http-equiv=\"Content-Type\" content=\"text/html; charset=UTF-8\" />\n");
        sb.append("<title>Relatório Mensal - ").append(esc(r.instancia.getNome()))
          .append(" - ").append(esc(r.mesRotulo)).append("</title>\n");
        sb.append("<style type=\"text/css\">\n");
        sb.append(cssDocumento());
        sb.append("</style>\n");
        sb.append("</head>\n");
        sb.append("<body>\n");

        // ==================== PÁGINA 1: VISÃO EXECUTIVA (GESTOR) ====================
        escreverCabecalho(sb, r);
        escreverSecaoFarol(sb, r);
        escreverSecaoKpis(sb, r);
        escreverSecaoWaffles(sb, r);
        if (r.financeiro != null) {
            escreverSecaoFinanceira(sb, r.financeiro);
        }
        escreverSecaoSintese(sb, r);

        // ==================== PÁGINA 2: ANEXO OPERACIONAL (ANALISTA) ====================
        sb.append("<div class=\"quebra-pagina\">\n");
        escreverCabecalhoAnexo(sb, r);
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
            + "    content: \"TrackCommerce — Relatório Mensal de Infraestrutura\";\n"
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
            + "h1 { font-size: 14pt; font-weight: bold; margin: 0 0 2px 0; color: #111827; }\n"
            + "h2 {\n"
            + "  font-size: 9.5pt;\n"
            + "  font-weight: bold;\n"
            + "  text-transform: uppercase;\n"
            + "  letter-spacing: 0.4px;\n"
            + "  color: #111827;\n"
            + "  border-bottom: 1px solid #d1d5db;\n"
            + "  padding-bottom: 3px;\n"
            + "  margin: 13px 0 7px 0;\n"
            + "}\n"
            + "p { margin: 0 0 5px 0; }\n"
            + ".cabecalho-doc {\n"
            + "  width: 100%;\n"
            + "  border-bottom: 2px solid #1f2937;\n"
            + "  padding-bottom: 7px;\n"
            + "  margin-bottom: 8px;\n"
            + "}\n"
            + ".cabecalho-esq { vertical-align: top; width: 62%; }\n"
            + ".cabecalho-dir { vertical-align: top; width: 38%; text-align: right; font-size: 8.2pt; color: #4b5563; }\n"
            + ".marca { font-size: 8pt; font-weight: bold; color: #4b5563; text-transform: uppercase; letter-spacing: 0.8px; margin-bottom: 2px; }\n"
            + ".subtitulo { font-size: 8.5pt; color: #4b5563; margin-top: 2px; }\n"
            + ".ficha-linha {\n"
            + "  font-size: 8pt;\n"
            + "  color: #4b5563;\n"
            + "  border-bottom: 1px solid #e5e7eb;\n"
            + "  padding: 0 0 6px 0;\n"
            + "  margin-bottom: 8px;\n"
            + "}\n"
            + ".bloco-farol { width: 100%; border: 1px solid #d1d5db; margin-top: 4px; }\n"
            + ".farol-geral-cel { width: 46%; padding: 9px 10px; vertical-align: top; border-right: 1px solid #d1d5db; }\n"
            + ".farol-comp-cel { width: 54%; padding: 7px 10px; vertical-align: top; }\n"
            + ".semaforo-tabela { margin-bottom: 5px; }\n"
            + ".semaforo-tabela td { padding-right: 5px; vertical-align: middle; }\n"
            + ".luz { width: 12px; height: 12px; border-radius: 6px; border: 1px solid #9ca3af; background-color: #e5e7eb; font-size: 1px; line-height: 1px; }\n"
            + ".luz-verde { background-color: #15803d; border-color: #15803d; }\n"
            + ".luz-amarelo { background-color: #b45309; border-color: #b45309; }\n"
            + ".luz-vermelho { background-color: #b91c1c; border-color: #b91c1c; }\n"
            + ".status-principal { font-size: 12pt; font-weight: bold; color: #111827; padding-left: 4px; }\n"
            + ".texto-resumo { font-size: 8.3pt; color: #374151; }\n"
            + ".tab-mini-farois { width: 100%; }\n"
            + ".tab-mini-farois td { padding: 3px 4px; font-size: 8.3pt; border-bottom: 1px solid #f3f4f6; }\n"
            + ".tab-mini-farois tr.ultima td { border-bottom: none; }\n"
            + ".ponto { width: 9px; height: 9px; border-radius: 5px; font-size: 1px; line-height: 1px; }\n"
            + ".st-verde { color: #15803d; font-weight: bold; }\n"
            + ".st-amarelo { color: #b45309; font-weight: bold; }\n"
            + ".st-vermelho { color: #b91c1c; font-weight: bold; }\n"
            + ".tab-kpis { width: 100%; border: 1px solid #d1d5db; }\n"
            + ".tab-kpis td { width: 25%; padding: 7px 8px; border-right: 1px solid #d1d5db; vertical-align: top; }\n"
            + ".tab-kpis td.ultima { border-right: none; }\n"
            + ".kpi-label { font-size: 7.5pt; color: #6b7280; text-transform: uppercase; }\n"
            + ".kpi-valor { font-size: 12.5pt; font-weight: bold; color: #111827; margin: 2px 0; }\n"
            + ".kpi-sub { font-size: 7.5pt; color: #4b5563; }\n"
            + ".tab-waffles { width: 100%; margin-top: 2px; }\n"
            + ".tab-waffles td.col-waffle { width: 49%; vertical-align: top; border: 1px solid #d1d5db; padding: 8px 9px; }\n"
            + ".tab-waffles td.col-espaco { width: 2%; }\n"
            + ".waffle-titulo { font-size: 8.5pt; font-weight: bold; color: #111827; margin-bottom: 2px; }\n"
            + ".waffle-sub { font-size: 7.5pt; color: #6b7280; margin-bottom: 6px; }\n"
            + ".waffle-layout { width: 100%; }\n"
            + ".waffle-grade-cel { width: 126px; vertical-align: top; }\n"
            + ".waffle-legenda-cel { vertical-align: top; padding-left: 8px; }\n"
            + ".waffle-grid { border-collapse: collapse; }\n"
            + ".waffle-grid td { width: 10px; height: 10px; border: 1.5px solid #ffffff; font-size: 1px; line-height: 1px; padding: 0; }\n"
            + ".legenda-tab { width: 100%; }\n"
            + ".legenda-tab td { padding: 2px 2px; font-size: 7.8pt; vertical-align: middle; }\n"
            + ".legenda-cor { width: 9px; height: 9px; font-size: 1px; line-height: 1px; }\n"
            + ".legenda-pct { text-align: right; font-weight: bold; color: #111827; white-space: nowrap; }\n"
            + ".bloco-financeiro { width: 100%; border: 1px solid #d1d5db; margin-top: 8px; }\n"
            + ".bloco-financeiro td { padding: 6px 8px; font-size: 8.2pt; border-right: 1px solid #e5e7eb; }\n"
            + ".bloco-financeiro td.ultima { border-right: none; }\n"
            + ".tab-sintese { width: 100%; }\n"
            + ".tab-sintese td { width: 50%; vertical-align: top; padding-right: 10px; }\n"
            + ".tab-sintese td.dir { padding-right: 0; padding-left: 10px; border-left: 1px solid #e5e7eb; }\n"
            + ".lista-simples { margin: 3px 0 0 0; padding-left: 14px; }\n"
            + ".lista-simples li { margin-bottom: 4px; font-size: 8.3pt; color: #374151; }\n"
            + ".quebra-pagina { page-break-before: always; }\n"
            + ".tab-dados { width: 100%; border: 1px solid #d1d5db; margin-top: 4px; }\n"
            + ".tab-dados th {\n"
            + "  background-color: #f3f4f6;\n"
            + "  color: #111827;\n"
            + "  font-size: 7.8pt;\n"
            + "  font-weight: bold;\n"
            + "  text-align: left;\n"
            + "  padding: 5px 6px;\n"
            + "  border-bottom: 1px solid #9ca3af;\n"
            + "  border-right: 1px solid #e5e7eb;\n"
            + "}\n"
            + ".tab-dados td {\n"
            + "  font-size: 7.8pt;\n"
            + "  color: #374151;\n"
            + "  padding: 4px 6px;\n"
            + "  border-bottom: 1px solid #e5e7eb;\n"
            + "  border-right: 1px solid #f3f4f6;\n"
            + "  vertical-align: top;\n"
            + "}\n"
            + ".num { text-align: right; }\n"
            + ".centro { text-align: center; }\n"
            + ".nota-rodape { font-size: 7.5pt; color: #6b7280; margin-top: 5px; }\n";
    }

    private void escreverCabecalho(StringBuilder sb, ResumoRelatorio r) {
        sb.append("<table class=\"cabecalho-doc\"><tr>\n");
        sb.append("<td class=\"cabecalho-esq\">\n");
        sb.append("<div class=\"marca\">TrackCommerce</div>\n");
        sb.append("<h1>Relatório Mensal de Saúde do Servidor</h1>\n");
        sb.append("<div class=\"subtitulo\"><strong>Servidor:</strong> ").append(esc(r.instancia.getNome()));
        if (!r.instancia.getDescricao().isEmpty()) {
            sb.append(" — ").append(esc(r.instancia.getDescricao()));
        }
        sb.append("</div>\n");
        sb.append("<div class=\"subtitulo\"><strong>Empresa:</strong> ").append(esc(r.instancia.getEmpresa()))
          .append(" | <strong>Identificador:</strong> ").append(esc(r.instancia.getIdentificador())).append("</div>\n");
        sb.append("</td>\n");
        sb.append("<td class=\"cabecalho-dir\">\n");
        sb.append("<div><strong>Competência:</strong> ").append(esc(r.mesRotulo)).append("</div>\n");
        sb.append("<div><strong>Período:</strong> ").append(esc(r.periodoInicio)).append(" a ").append(esc(r.periodoFim)).append("</div>\n");
        sb.append("<div><strong>Emitido em:</strong> ").append(esc(r.emitidoEm)).append("</div>\n");
        sb.append("</td>\n");
        sb.append("</tr></table>\n");

        if (r.fichaTecnica != null) {
            List<String> partes = new ArrayList<>();
            if (r.fichaTecnica.os != null) partes.add("SO: " + r.fichaTecnica.os);
            if (r.fichaTecnica.vcpus != null) partes.add("vCPUs: " + r.fichaTecnica.vcpus);
            if (r.fichaTecnica.ramTotalGb != null) partes.add("RAM: " + fmt1(r.fichaTecnica.ramTotalGb) + " GB");
            if (r.fichaTecnica.discoTotalGb != null) partes.add("Disco: " + fmt1(r.fichaTecnica.discoTotalGb) + " GB");
            if (r.fichaTecnica.usoAtualCpu != null) partes.add("Último uso CPU: " + fmt1(r.fichaTecnica.usoAtualCpu) + "%");
            if (r.fichaTecnica.usoAtualRam != null) partes.add("RAM: " + fmt1(r.fichaTecnica.usoAtualRam) + "%");
            if (r.fichaTecnica.usoAtualDisco != null) partes.add("Disco: " + fmt1(r.fichaTecnica.usoAtualDisco) + "%");
            if (!partes.isEmpty()) {
                sb.append("<div class=\"ficha-linha\"><strong>Especificação da Instância:</strong> ")
                  .append(esc(String.join(" | ", partes))).append("</div>\n");
            }
        }
    }

    private void escreverSecaoFarol(StringBuilder sb, ResumoRelatorio r) {
        sb.append("<h2>1. Situação Geral (Farol de Saúde)</h2>\n");
        sb.append("<table class=\"bloco-farol\"><tr>\n");

        // Esquerda: Farol principal
        sb.append("<td class=\"farol-geral-cel\">\n");
        sb.append("<table class=\"semaforo-tabela\"><tr>\n");
        sb.append("<td><div class=\"luz").append("vermelho".equals(r.farolCor) ? " luz-vermelho" : "").append("\">&#160;</div></td>\n");
        sb.append("<td><div class=\"luz").append("amarelo".equals(r.farolCor) ? " luz-amarelo" : "").append("\">&#160;</div></td>\n");
        sb.append("<td><div class=\"luz").append("verde".equals(r.farolCor) ? " luz-verde" : "").append("\">&#160;</div></td>\n");
        sb.append("<td class=\"status-principal st-").append(esc(r.farolCor)).append("\">")
          .append(esc(r.farolStatus.toUpperCase(Locale.ROOT))).append("</td>\n");
        sb.append("</tr></table>\n");
        sb.append("<p class=\"texto-resumo\">").append(esc(r.farolResumo)).append("</p>\n");
        sb.append("</td>\n");

        // Direita: 4 Mini-faróis por componente
        sb.append("<td class=\"farol-comp-cel\">\n");
        sb.append("<table class=\"tab-mini-farois\">\n");
        for (int i = 0; i < r.componentes.size(); i++) {
            ResumoRelatorio.ComponenteStats cs = r.componentes.get(i);
            String trClass = (i == r.componentes.size() - 1) ? " class=\"ultima\"" : "";
            sb.append("<tr").append(trClass).append(">\n");
            sb.append("<td style=\"width: 14px;\"><div class=\"ponto\" style=\"background-color: ")
              .append(corStatusHex(cs.farolCor)).append(";\">&#160;</div></td>\n");
            sb.append("<td><strong>").append(esc(cs.nome)).append("</strong></td>\n");
            sb.append("<td class=\"st-").append(esc(cs.farolCor)).append("\" style=\"width: 62px;\">")
              .append(esc(cs.farolStatus)).append("</td>\n");
            sb.append("<td class=\"num\" style=\"width: 78px; color: #4b5563;\">")
              .append(cs.total).append(" alerta(s)</td>\n");
            sb.append("</tr>\n");
        }
        sb.append("</table>\n");
        sb.append("</td>\n");

        sb.append("</tr></table>\n");
    }

    private void escreverSecaoKpis(StringBuilder sb, ResumoRelatorio r) {
        sb.append("<h2>2. Indicadores Consolidados do Mês</h2>\n");
        sb.append("<table class=\"tab-kpis\"><tr>\n");

        // KPI 1: Estabilidade
        sb.append("<td>\n");
        sb.append("<div class=\"kpi-label\">Estabilidade no Mês</div>\n");
        sb.append("<div class=\"kpi-valor\">").append(fmt1(r.estabilidadePct)).append("%</div>\n");
        sb.append("<div class=\"kpi-sub\">Tempo sem estado crítico</div>\n");
        sb.append("</td>\n");

        // KPI 2: Total de alertas
        sb.append("<td>\n");
        sb.append("<div class=\"kpi-label\">Total de Alertas</div>\n");
        sb.append("<div class=\"kpi-valor\">").append(r.totalAlertas).append("</div>\n");
        sb.append("<div class=\"kpi-sub\">").append(r.criticos).append(" críticos | ").append(r.avisos).append(" avisos</div>\n");
        sb.append("</td>\n");

        // KPI 3: Tempo Médio de Normalização (MTTR) e Resolução
        sb.append("<td>\n");
        sb.append("<div class=\"kpi-label\">Normalização Média</div>\n");
        sb.append("<div class=\"kpi-valor\">").append(esc(r.tempoMedioNormalizacaoTexto)).append("</div>\n");
        sb.append("<div class=\"kpi-sub\">Resolução: ").append(fmt1(r.taxaResolucaoPct)).append("% (")
          .append(r.resolvidos).append("/").append(r.totalAlertas).append(")</div>\n");
        sb.append("</td>\n");

        // KPI 4: Tendência no Mês
        sb.append("<td class=\"ultima\">\n");
        sb.append("<div class=\"kpi-label\">Tendência no Mês</div>\n");
        sb.append("<div class=\"kpi-valor\" style=\"font-size: 10.5pt; padding-top: 2px;\">")
          .append(esc(r.tendenciaTitulo)).append("</div>\n");
        sb.append("<div class=\"kpi-sub\">").append(esc(r.tendenciaTexto)).append("</div>\n");
        sb.append("</td>\n");

        sb.append("</tr></table>\n");
    }

    private void escreverSecaoWaffles(StringBuilder sb, ResumoRelatorio r) {
        sb.append("<h2>3. Proporção Visual (Grade de 100 Quadrados — Cada Quadrado = 1%)</h2>\n");
        sb.append("<table class=\"tab-waffles\"><tr>\n");

        // Waffle W1
        sb.append("<td class=\"col-waffle\">\n");
        sb.append("<div class=\"waffle-titulo\">Distribuição de Alertas por Componente</div>\n");
        sb.append("<div class=\"waffle-sub\">");
        sb.append(r.semAlertas
                ? "Nenhum alerta registrado no mês fechado."
                : "Total de " + r.totalAlertas + " ocorrência(s) distribuídas por componente.");
        sb.append("</div>\n");
        escreverGradeWaffle(sb, r.waffleComponentes, true);
        sb.append("</td>\n");

        sb.append("<td class=\"col-espaco\">&#160;</td>\n");

        // Waffle W2
        sb.append("<td class=\"col-waffle\">\n");
        sb.append("<div class=\"waffle-titulo\">Saúde do Tempo no Mês</div>\n");
        sb.append("<div class=\"waffle-sub\">Proporção das horas do mês em cada estado operacional.</div>\n");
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
        while (cores100.size() < 100) {
            cores100.add("#e5e7eb");
        }

        sb.append("<table class=\"waffle-layout\"><tr>\n");
        sb.append("<td class=\"waffle-grade-cel\">\n");
        sb.append("<table class=\"waffle-grid\">\n");
        for (int linha = 0; linha < 10; linha++) {
            sb.append("<tr>");
            for (int col = 0; col < 10; col++) {
                String cor = cores100.get(linha * 10 + col);
                sb.append("<td style=\"background-color: ").append(cor).append(";\">&#160;</td>");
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

    private void escreverSecaoFinanceira(StringBuilder sb, ResumoRelatorio.FinanceiroMensal fin) {
        sb.append("<h2>4. Resumo Financeiro e Impacto Estimado</h2>\n");
        sb.append("<table class=\"bloco-financeiro\"><tr>\n");
        sb.append("<td><strong>Dias Apurados:</strong> ").append(fin.diasApurados).append("</td>\n");
        sb.append("<td><strong>Custo Mensal Ref.:</strong> ")
          .append(fin.custoMensalEstimado != null ? "US$ " + fmt2(fin.custoMensalEstimado) : "N/A")
          .append("</td>\n");
        sb.append("<td><strong>Downtime Acumulado:</strong> ").append(fmt1(fin.downtimeMinutos)).append(" min</td>\n");
        sb.append("<td class=\"ultima\"><strong>Impacto Estimado:</strong> US$ ")
          .append(fmt2(fin.impactoTotalDowntime)).append("</td>\n");
        sb.append("</tr></table>\n");
    }

    private void escreverSecaoSintese(StringBuilder sb, ResumoRelatorio r) {
        String numSecao = r.financeiro != null ? "5" : "4";
        sb.append("<h2>").append(numSecao).append(". Síntese Executiva e Recomendações</h2>\n");
        sb.append("<table class=\"tab-sintese\"><tr>\n");

        sb.append("<td>\n");
        sb.append("<p><strong>Principais Destaques</strong></p>\n");
        sb.append("<ul class=\"lista-simples\">\n");
        for (String d : r.destaques) {
            sb.append("<li>").append(esc(d)).append("</li>\n");
        }
        sb.append("</ul>\n");
        sb.append("</td>\n");

        sb.append("<td class=\"dir\">\n");
        sb.append("<p><strong>Ações Recomendadas</strong></p>\n");
        sb.append("<ul class=\"lista-simples\">\n");
        for (String rec : r.recomendacoes) {
            sb.append("<li>").append(esc(rec)).append("</li>\n");
        }
        sb.append("</ul>\n");
        sb.append("</td>\n");

        sb.append("</tr></table>\n");
    }

    private void escreverCabecalhoAnexo(StringBuilder sb, ResumoRelatorio r) {
        sb.append("<table class=\"cabecalho-doc\"><tr>\n");
        sb.append("<td class=\"cabecalho-esq\">\n");
        sb.append("<div class=\"marca\">Anexo Operacional — Equipe Técnica</div>\n");
        sb.append("<h1>Detalhamento Técnico de Incidentes</h1>\n");
        sb.append("<div class=\"subtitulo\"><strong>Servidor:</strong> ").append(esc(r.instancia.getNome()))
          .append(" | <strong>Identificador:</strong> ").append(esc(r.instancia.getIdentificador())).append("</div>\n");
        sb.append("</td>\n");
        sb.append("<td class=\"cabecalho-dir\">\n");
        sb.append("<div><strong>Competência:</strong> ").append(esc(r.mesRotulo)).append("</div>\n");
        sb.append("<div><strong>Reincidência Geral:</strong> ").append(fmt1(r.taxaReincidenciaPct)).append("%</div>\n");
        sb.append("</td>\n");
        sb.append("</tr></table>\n");
    }

    private void escreverTabelaComponentes(StringBuilder sb, ResumoRelatorio r) {
        sb.append("<h2>Resumo Consolidado por Componente</h2>\n");
        sb.append("<table class=\"tab-dados\">\n");
        sb.append("<thead><tr>\n");
        sb.append("<th>Componente</th>\n");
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
        sb.append("<h2>Incidentes Registrados no Mês</h2>\n");
        if (r.incidentes.isEmpty()) {
            sb.append("<p style=\"color: #4b5563; margin-top: 6px;\">Nenhum incidente registrado durante o período analisado.</p>\n");
            return;
        }

        sb.append("<table class=\"tab-dados\">\n");
        sb.append("<thead><tr>\n");
        sb.append("<th style=\"width: 18%;\">Início</th>\n");
        sb.append("<th style=\"width: 19%;\">Componente</th>\n");
        sb.append("<th style=\"width: 24%;\">Ocorrência</th>\n");
        sb.append("<th class=\"centro\" style=\"width: 10%;\">Nível</th>\n");
        sb.append("<th class=\"num\" style=\"width: 11%;\">Duração</th>\n");
        sb.append("<th class=\"centro\" style=\"width: 10%;\">Status</th>\n");
        sb.append("<th class=\"centro\" style=\"width: 8%;\">Jira</th>\n");
        sb.append("</tr></thead>\n<tbody>\n");

        for (ResumoRelatorio.IncidenteResumo inc : r.incidentes) {
            String classeSev = "Crítico".equals(inc.severidade) ? "st-vermelho" : "st-amarelo";
            sb.append("<tr>\n");
            sb.append("<td>").append(esc(inc.dataInicio)).append("</td>\n");
            sb.append("<td>").append(esc(inc.componente)).append("</td>\n");
            sb.append("<td>").append(esc(inc.tipo)).append("</td>\n");
            sb.append("<td class=\"centro ").append(classeSev).append("\">").append(esc(inc.severidade)).append("</td>\n");
            sb.append("<td class=\"num\">").append(esc(inc.duracaoTexto)).append("</td>\n");
            sb.append("<td class=\"centro\">").append(esc(inc.status)).append("</td>\n");
            sb.append("<td class=\"centro\">").append(esc(inc.chaveJira)).append("</td>\n");
            sb.append("</tr>\n");
        }
        sb.append("</tbody></table>\n");

        if (r.totalAlertas > r.incidentes.size()) {
            sb.append("<div class=\"nota-rodape\">Exibindo os ")
              .append(r.incidentes.size()).append(" incidentes mais recentes de um total de ")
              .append(r.totalAlertas).append(" registros no mês.</div>\n");
        }
    }

    private static String corStatusHex(String farolCor) {
        if ("vermelho".equals(farolCor)) return "#b91c1c";
        if ("amarelo".equals(farolCor)) return "#b45309";
        return "#15803d";
    }

    private static String fmt1(double valor) {
        return String.format(Locale.forLanguageTag("pt-BR"), "%.1f", valor);
    }

    private static String fmt2(double valor) {
        return String.format(Locale.forLanguageTag("pt-BR"), "%.2f", valor);
    }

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
