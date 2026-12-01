package school.sptech.relatorio.service;

import com.fasterxml.jackson.databind.JsonNode;
import school.sptech.relatorio.model.InstanciaInfo;
import school.sptech.relatorio.model.ResumoRelatorio;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Calcula todas as métricas consolidadas do mês fechado para uma instância:
 * Farol geral, 4 mini-faróis, KPIs, 2 waffles (100 quadrados exatos via Maiores Restos),
 * resumo financeiro opcional, ficha técnica opcional, síntese executiva e lista de incidentes.
 */
public class CalculadoraMetricasService {

    private static final DateTimeFormatter FMT_DATA_BR = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter FMT_DATA_HORA_BR = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final DateTimeFormatter FMT_DATA_HORA_SEG_BR = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");
    private static final DateTimeFormatter FMT_ISO_ESPACO = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter FMT_ISO_ESPACO_MIN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private static final String[] MESES_PT = {
            "Janeiro", "Fevereiro", "Março", "Abril", "Maio", "Junho",
            "Julho", "Agosto", "Setembro", "Outubro", "Novembro", "Dezembro"
    };

    // Ordem segura: verifica 'rede' antes de 'cpu' para não confundir "Download" com "load"
    private static final Pattern PAT_REDE = Pattern.compile("rede|lat[eê]ncia|conex|download|upload|globalping|downtime");
    private static final Pattern PAT_DISCO = Pattern.compile("disco|armazenamento|leitura|escrita|\\bhd\\b|\\bssd\\b|iops");
    private static final Pattern PAT_RAM = Pattern.compile("\\bram\\b|mem[oó]ria|swap");
    private static final Pattern PAT_CPU = Pattern.compile("cpu|processamento|\\bload\\b");

    private static final String[][] CATEGORIAS = {
            {"cpu", "Processamento (CPU)", "#b91c1c"},
            {"ram", "Memória RAM", "#b45309"},
            {"disco", "Armazenamento (Disco)", "#1d4ed8"},
            {"rede", "Rede / Latência", "#15803d"}
    };

    private static class StatsInterno {
        String chave;
        String nome;
        String corHex;
        int total;
        int criticos;
        int avisos;
        int abertos;
        int abertosCriticos;
        int possiveisDowntimes;
        double maiorDuracaoMin;
    }

    private static class Intervalo {
        final LocalDateTime inicio;
        final LocalDateTime fim;

        Intervalo(LocalDateTime inicio, LocalDateTime fim) {
            this.inicio = inicio;
            this.fim = fim;
        }
    }

    private static class ItemWaffleInput {
        final String nome;
        final String corHex;
        final Integer quantidade;
        final double valor;

        ItemWaffleInput(String nome, String corHex, Integer quantidade, double valor) {
            this.nome = nome;
            this.corHex = corHex;
            this.quantidade = quantidade;
            this.valor = valor;
        }
    }

    private static class IncidenteOrdenavel {
        final ResumoRelatorio.IncidenteResumo resumo;
        final LocalDateTime inicio;
        final double duracaoMin;

        IncidenteOrdenavel(ResumoRelatorio.IncidenteResumo resumo, LocalDateTime inicio, double duracaoMin) {
            this.resumo = resumo;
            this.inicio = inicio;
            this.duracaoMin = duracaoMin;
        }
    }

    public ResumoRelatorio calcularMesFechado(InstanciaInfo instancia,
                                              YearMonth mes,
                                              JsonNode alertasJson,
                                              JsonNode atualJson,
                                              JsonNode pricingJson,
                                              LocalDateTime emitidoEm) {
        LocalDateTime inicioJanela = mes.atDay(1).atStartOfDay();
        LocalDateTime fimJanela = mes.atEndOfMonth().atTime(23, 59, 59);
        LocalDateTime meioJanela = mes.atDay(15).atTime(23, 59, 59);
        double totalMinutosMes = mes.lengthOfMonth() * 24.0 * 60.0;

        String idNorm = instancia.getIdentificadorCanonico();
        JsonNode alertasBrutos = encontrarAlertasDaMaquina(alertasJson, idNorm);

        Map<String, StatsInterno> statsPorCat = new LinkedHashMap<>();
        for (String[] cat : CATEGORIAS) {
            StatsInterno st = new StatsInterno();
            st.chave = cat[0];
            st.nome = cat[1];
            st.corHex = cat[2];
            statsPorCat.put(cat[0], st);
        }

        List<IncidenteOrdenavel> incidentes = new ArrayList<>();
        List<Intervalo> intervalosTodos = new ArrayList<>();
        List<Intervalo> intervalosCriticos = new ArrayList<>();
        Map<String, Integer> contagemPorDia = new HashMap<>();

        int alertasPrimeiraQuinzena = 0;
        int alertasSegundaQuinzena = 0;
        double somaDuracaoEncerradosMin = 0.0;
        int qtdEncerrados = 0;
        int possiveisDowntimes = 0;
        int abertosCriticos = 0;
        IncidenteOrdenavel maiorIncidente = null;

        if (alertasBrutos != null && alertasBrutos.isArray()) {
            for (JsonNode item : alertasBrutos) {
                LocalDateTime dtInicio = parseDataAlerta(texto(item, "DataInicioAlerta"));
                if (dtInicio == null) {
                    continue;
                }
                LocalDateTime dtFim = parseDataAlerta(texto(item, "DataFimAlerta"));
                boolean emAberto = (dtFim == null);
                LocalDateTime fimReal = emAberto ? fimJanela : dtFim;

                // Ignora alertas completamente fora do mês fechado
                if (fimReal.isBefore(inicioJanela) || dtInicio.isAfter(fimJanela)) {
                    continue;
                }

                LocalDateTime inicioRecorte = dtInicio.isBefore(inicioJanela) ? inicioJanela : dtInicio;
                LocalDateTime fimRecorte = fimReal.isAfter(fimJanela) ? fimJanela : fimReal;
                if (fimRecorte.isBefore(inicioRecorte)) {
                    fimRecorte = inicioRecorte;
                }

                double duracaoRealMin = Math.max(0.0, Duration.between(dtInicio, fimReal).toSeconds() / 60.0);
                String compRaw = texto(item, "ComponenteEmAlerta");
                String tipoRaw = texto(item, "Tipo_alerta").toUpperCase(Locale.ROOT);
                String categoria = categorizarComponente(compRaw);
                boolean ehCritico = tipoRaw.equals("CRITICO")
                        || tipoRaw.equals("CRÍTICO")
                        || tipoRaw.equals("POSSIVEL_DOWNTIME");
                boolean ehDowntime = tipoRaw.equals("POSSIVEL_DOWNTIME");

                if (ehDowntime) possiveisDowntimes++;
                if (emAberto && ehCritico) abertosCriticos++;

                StatsInterno st = statsPorCat.get(categoria);
                st.total++;
                if (ehCritico) st.criticos++;
                else st.avisos++;
                if (emAberto) st.abertos++;
                if (emAberto && ehCritico) st.abertosCriticos++;
                if (ehDowntime) st.possiveisDowntimes++;
                if (duracaoRealMin > st.maiorDuracaoMin) st.maiorDuracaoMin = duracaoRealMin;

                intervalosTodos.add(new Intervalo(inicioRecorte, fimRecorte));
                if (ehCritico) {
                    intervalosCriticos.add(new Intervalo(inicioRecorte, fimRecorte));
                }

                if (!emAberto) {
                    somaDuracaoEncerradosMin += duracaoRealMin;
                    qtdEncerrados++;
                }

                if (!dtInicio.isAfter(meioJanela)) {
                    alertasPrimeiraQuinzena++;
                } else {
                    alertasSegundaQuinzena++;
                }

                String diaChave = dtInicio.format(FMT_DATA_BR);
                contagemPorDia.put(diaChave, contagemPorDia.getOrDefault(diaChave, 0) + 1);

                ResumoRelatorio.IncidenteResumo inc = new ResumoRelatorio.IncidenteResumo();
                inc.dataInicio = dtInicio.format(FMT_DATA_HORA_SEG_BR);
                inc.duracaoTexto = emAberto
                        ? formatarDuracao(duracaoRealMin) + " (aberto)"
                        : formatarDuracao(duracaoRealMin);
                inc.componente = compRaw.isEmpty() ? st.nome : compRaw;
                inc.tipo = derivarTipoAlerta(compRaw, tipoRaw);
                inc.severidade = ehCritico ? "Crítico" : "Aviso";
                inc.status = emAberto ? "Pendente" : "Resolvido";
                String jira = texto(item, "chaveJira");
                inc.chaveJira = jira.isEmpty() ? "-" : jira;

                IncidenteOrdenavel ord = new IncidenteOrdenavel(inc, dtInicio, duracaoRealMin);
                if (maiorIncidente == null || duracaoRealMin > maiorIncidente.duracaoMin) {
                    maiorIncidente = ord;
                }
                incidentes.add(ord);
            }
        }

        incidentes.sort(Comparator.comparing((IncidenteOrdenavel i) -> i.inicio).reversed());

        int totalAlertas = incidentes.size();
        int criticos = 0;
        int abertos = 0;
        for (IncidenteOrdenavel inc : incidentes) {
            if ("Crítico".equals(inc.resumo.severidade)) criticos++;
            if (!"Resolvido".equals(inc.resumo.status)) abertos++;
        }
        int avisos = totalAlertas - criticos;
        int resolvidos = totalAlertas - abertos;

        int reincidentesTotal = 0;
        List<ResumoRelatorio.ComponenteStats> componentes = new ArrayList<>();
        for (StatsInterno st : statsPorCat.values()) {
            if (st.total > 1) {
                reincidentesTotal += st.total;
            }
            String[] farolComp = classificarFarolComponente(st);
            ResumoRelatorio.ComponenteStats cs = new ResumoRelatorio.ComponenteStats();
            cs.chave = st.chave;
            cs.nome = st.nome;
            cs.corHex = st.corHex;
            cs.farolCor = farolComp[0];
            cs.farolStatus = farolComp[1];
            cs.total = st.total;
            cs.criticos = st.criticos;
            cs.avisos = st.avisos;
            cs.abertos = st.abertos;
            cs.reincidentes = st.total > 1 ? st.total - 1 : 0;
            cs.maiorDuracaoMin = arredondar1(st.maiorDuracaoMin);
            cs.maiorDuracaoTexto = st.total > 0 ? formatarDuracao(st.maiorDuracaoMin) : "-";
            componentes.add(cs);
        }

        // Saúde do tempo no mês fechado (união de intervalos sem dupla contagem)
        double minCritico = Math.min(totalMinutosMes, somarMinutosUniao(intervalosCriticos));
        double minQualquerAlerta = Math.min(totalMinutosMes, somarMinutosUniao(intervalosTodos));
        double minAvisoExclusivo = Math.max(0.0, minQualquerAlerta - minCritico);
        double minEstavel = Math.max(0.0, totalMinutosMes - minQualquerAlerta);

        double estabilidadePct = arredondar1(((totalMinutosMes - minCritico) / totalMinutosMes) * 100.0);
        double taxaResolucaoPct = totalAlertas > 0 ? arredondar1((resolvidos * 100.0) / totalAlertas) : 100.0;
        double taxaReincidenciaPct = totalAlertas > 0 ? arredondar1((reincidentesTotal * 100.0) / totalAlertas) : 0.0;
        String mttrTexto = qtdEncerrados > 0
                ? formatarDuracao(somaDuracaoEncerradosMin / qtdEncerrados)
                : "N/A";

        // Tendência no mês (2ª quinzena vs. 1ª quinzena)
        String tendenciaDirecao = "estavel";
        String tendenciaTitulo = "Estável";
        String tendenciaTexto = "Sem variação relevante entre as quinzenas";
        if (alertasPrimeiraQuinzena == 0 && alertasSegundaQuinzena == 0) {
            tendenciaTitulo = "Sem alertas";
            tendenciaTexto = "Sem ocorrências nas duas quinzenas";
        } else if (alertasPrimeiraQuinzena == 0 && alertasSegundaQuinzena > 0) {
            tendenciaDirecao = "piora";
            tendenciaTitulo = "Aumento";
            tendenciaTexto = alertasSegundaQuinzena + " alerta(s) na 2ª metade do mês";
        } else {
            int varPct = (int) Math.round(((alertasSegundaQuinzena - alertasPrimeiraQuinzena) * 100.0) / alertasPrimeiraQuinzena);
            if (varPct <= -10) {
                tendenciaDirecao = "melhora";
                tendenciaTitulo = "Melhora (" + varPct + "%)";
                tendenciaTexto = "Queda na 2ª metade vs. 1ª metade do mês";
            } else if (varPct >= 10) {
                tendenciaDirecao = "piora";
                tendenciaTitulo = "Aumento (+" + varPct + "%)";
                tendenciaTexto = "Alta na 2ª metade vs. 1ª metade do mês";
            } else {
                tendenciaTitulo = "Estável";
                tendenciaTexto = "Ritmo semelhante nas duas quinzenas";
            }
        }

        String[] farolGeral = classificarFarolGeral(totalAlertas, criticos, abertos, abertosCriticos, possiveisDowntimes, estabilidadePct);

        // Waffle W1: Distribuição de alertas por componente (100 quadrados)
        List<ResumoRelatorio.SegmentoWaffle> waffleComp;
        if (totalAlertas == 0) {
            ResumoRelatorio.SegmentoWaffle unico = new ResumoRelatorio.SegmentoWaffle();
            unico.nome = "Sem incidentes no mês";
            unico.corHex = "#15803d";
            unico.quantidade = 0;
            unico.percentual = 100.0;
            unico.quadrados = 100;
            waffleComp = List.of(unico);
        } else {
            List<ItemWaffleInput> entradasW1 = new ArrayList<>();
            for (ResumoRelatorio.ComponenteStats cs : componentes) {
                entradasW1.add(new ItemWaffleInput(cs.nome, cs.corHex, cs.total, cs.total));
            }
            waffleComp = distribuir100Quadrados(entradasW1);
        }

        // Waffle W2: Saúde do tempo no mês (100 quadrados)
        List<ItemWaffleInput> entradasW2 = List.of(
                new ItemWaffleInput("Operação Estável", "#15803d", null, minEstavel),
                new ItemWaffleInput("Em Aviso / Moderado", "#b45309", null, minAvisoExclusivo),
                new ItemWaffleInput("Em Estado Crítico", "#b91c1c", null, minCritico)
        );
        List<ResumoRelatorio.SegmentoWaffle> waffleTempo = distribuir100Quadrados(entradasW2);

        // Destaques e Recomendações (linguagem executiva para o Geraldo)
        List<String> destaques = new ArrayList<>();
        List<String> recomendacoes = new ArrayList<>();
        if (totalAlertas == 0) {
            destaques.add("Nenhum incidente de hardware ou disponibilidade foi registrado durante o mês fechado.");
            recomendacoes.add("Manter o monitoramento ativo e revisar periodicamente os limiares antes de campanhas comerciais.");
        } else {
            ResumoRelatorio.ComponenteStats topComp = componentes.stream()
                    .max(Comparator.comparingInt(c -> c.total))
                    .orElse(null);
            if (topComp != null && topComp.total > 0) {
                int pctTop = (int) Math.round((topComp.total * 100.0) / totalAlertas);
                destaques.add(topComp.nome + " concentrou " + pctTop + "% dos alertas do mês ("
                        + topComp.total + " de " + totalAlertas + " ocorrências).");
            }

            Map.Entry<String, Integer> diaPico = contagemPorDia.entrySet().stream()
                    .max(Map.Entry.comparingByValue())
                    .orElse(null);
            if (diaPico != null) {
                destaques.add("Maior concentração diária registrada em " + diaPico.getKey()
                        + ", com " + diaPico.getValue() + " alerta(s).");
            }

            if (maiorIncidente != null) {
                destaques.add("Incidente mais prolongado: " + maiorIncidente.resumo.componente
                        + " (" + maiorIncidente.resumo.severidade + "), com duração de "
                        + maiorIncidente.resumo.duracaoTexto + ".");
            }

            if (abertos > 0) {
                recomendacoes.add("Há " + abertos + " alerta(s) ainda pendente(s) neste servidor — priorizar atuação da equipe técnica.");
            }
            if (topComp != null && topComp.total >= 2) {
                switch (topComp.chave) {
                    case "ram" -> recomendacoes.add("Avaliar capacidade de Memória RAM ou processos com crescimento contínuo antes do próximo pico comercial.");
                    case "cpu" -> recomendacoes.add("Investigar carga de processamento nos horários de pico e avaliar escalonamento de vCPUs.");
                    case "disco" -> recomendacoes.add("Revisar políticas de limpeza de logs, rotação de arquivos e capacidade de armazenamento.");
                    case "rede" -> recomendacoes.add("Verificar rotas de rede, conexões simultâneas e latência externa com a equipe de infraestrutura.");
                    default -> { }
                }
            }
            if ("piora".equals(tendenciaDirecao)) {
                recomendacoes.add("O volume de alertas cresceu na segunda metade do mês — recomenda-se revisão preventiva com o Analista de TI.");
            } else if ("melhora".equals(tendenciaDirecao)) {
                recomendacoes.add("Os alertas reduziram na segunda metade do mês, indicando estabilização após ajustes recentes.");
            }
            if (recomendacoes.isEmpty()) {
                recomendacoes.add("Manter acompanhamento mensal e revisar limiares de alerta junto à equipe técnica.");
            }
        }

        ResumoRelatorio resumo = new ResumoRelatorio();
        resumo.instancia = instancia;
        resumo.mesCodigo = mes.toString();
        resumo.mesRotulo = formatarMesRotulo(mes);
        resumo.periodoInicio = inicioJanela.format(FMT_DATA_BR);
        resumo.periodoFim = fimJanela.format(FMT_DATA_BR);
        resumo.emitidoEm = (emitidoEm != null ? emitidoEm : LocalDateTime.now()).format(FMT_DATA_HORA_BR);

        resumo.fichaTecnica = extrairFichaTecnica(atualJson);
        resumo.farolCor = farolGeral[0];
        resumo.farolStatus = farolGeral[1];
        resumo.farolResumo = farolGeral[2];

        resumo.estabilidadePct = estabilidadePct;
        resumo.totalAlertas = totalAlertas;
        resumo.criticos = criticos;
        resumo.avisos = avisos;
        resumo.abertos = abertos;
        resumo.resolvidos = resolvidos;
        resumo.taxaResolucaoPct = taxaResolucaoPct;
        resumo.taxaReincidenciaPct = taxaReincidenciaPct;
        resumo.tempoMedioNormalizacaoTexto = mttrTexto;
        resumo.tendenciaDirecao = tendenciaDirecao;
        resumo.tendenciaTitulo = tendenciaTitulo;
        resumo.tendenciaTexto = tendenciaTexto;

        resumo.componentes = componentes;
        resumo.waffleComponentes = waffleComp;
        resumo.waffleTempo = waffleTempo;
        resumo.semAlertas = (totalAlertas == 0);
        resumo.financeiro = extrairFinanceiroMes(pricingJson, idNorm, mes);
        resumo.destaques = destaques;
        resumo.recomendacoes = recomendacoes;

        List<ResumoRelatorio.IncidenteResumo> listaLimitada = new ArrayList<>();
        int limite = Math.min(40, incidentes.size());
        for (int i = 0; i < limite; i++) {
            listaLimitada.add(incidentes.get(i).resumo);
        }
        resumo.incidentes = listaLimitada;
        return resumo;
    }

    public static String formatarMesRotulo(YearMonth mes) {
        return MESES_PT[mes.getMonthValue() - 1] + "/" + mes.getYear();
    }

    public static String categorizarComponente(String nomeComponente) {
        String txt = nomeComponente == null ? "" : nomeComponente.toLowerCase(Locale.ROOT);
        if (PAT_REDE.matcher(txt).find()) return "rede";
        if (PAT_DISCO.matcher(txt).find()) return "disco";
        if (PAT_RAM.matcher(txt).find()) return "ram";
        if (PAT_CPU.matcher(txt).find()) return "cpu";
        return "cpu";
    }

    private static String derivarTipoAlerta(String componente, String tipoUpper) {
        if ("POSSIVEL_DOWNTIME".equals(tipoUpper)) return "Possível indisponibilidade";
        String comp = componente == null ? "" : componente.toLowerCase(Locale.ROOT);
        if (comp.contains("cpu") || comp.contains("processamento")) {
            return "CRITICO".equals(tipoUpper) || "CRÍTICO".equals(tipoUpper) ? "Sobrecarga de CPU" : "Pico de uso de CPU";
        }
        if (comp.contains("ram") || comp.contains("memória") || comp.contains("memoria")) {
            return "CRITICO".equals(tipoUpper) || "CRÍTICO".equals(tipoUpper) ? "Uso crítico de RAM" : "Uso elevado de RAM";
        }
        if (comp.contains("leitura")) return "I/O de leitura elevado";
        if (comp.contains("escrita")) return "I/O de escrita elevado";
        if (comp.contains("disco") || comp.contains("armazenamento")) return "Espaço em disco elevado";
        if (comp.contains("download")) return "Alto tráfego de download";
        if (comp.contains("upload")) return "Alto tráfego de upload";
        if (comp.contains("latência") || comp.contains("latencia")) return "Pico de latência";
        if (comp.contains("rede")) return "Anomalia de rede";
        return componente == null || componente.isBlank() ? "Alerta de monitoramento" : componente;
    }

    private static String[] classificarFarolComponente(StatsInterno st) {
        if (st.criticos >= 3 || st.abertosCriticos > 0 || st.possiveisDowntimes > 0) {
            return new String[]{"vermelho", "Crítico"};
        }
        if (st.criticos >= 1 || st.total >= 3 || st.abertos > 0) {
            return new String[]{"amarelo", "Atenção"};
        }
        return new String[]{"verde", "Estável"};
    }

    private static String[] classificarFarolGeral(int total, int criticos, int abertos,
                                                  int abertosCriticos, int possiveisDowntimes, double estabilidadePct) {
        if (criticos > 5 || abertosCriticos > 0 || possiveisDowntimes > 0 || estabilidadePct < 95.0) {
            return new String[]{
                    "vermelho",
                    "Crítico",
                    "O servidor exigiu atenção crítica no mês analisado e demanda ação corretiva prioritária."
            };
        }
        if (criticos >= 1 || total >= 5 || abertos > 0 || estabilidadePct < 99.0) {
            return new String[]{
                    "amarelo",
                    "Atenção",
                    "O servidor operou com estabilidade moderada, registrando oscilações que merecem acompanhamento preventivo."
            };
        }
        String resumo = total == 0
                ? "Excelente desempenho: nenhum incidente de hardware registrado no mês."
                : "Operação saudável ao longo do mês, com poucas ocorrências e rápida normalização.";
        return new String[]{"verde", "Estável", resumo};
    }

    /**
     * Método dos Maiores Restos: distribui os valores em exatamente 100 quadrados.
     */
    private static List<ResumoRelatorio.SegmentoWaffle> distribuir100Quadrados(List<ItemWaffleInput> itens) {
        double total = 0.0;
        for (ItemWaffleInput item : itens) {
            total += Math.max(0.0, item.valor);
        }

        List<ResumoRelatorio.SegmentoWaffle> resultado = new ArrayList<>();
        if (total <= 0.0) {
            for (ItemWaffleInput item : itens) {
                ResumoRelatorio.SegmentoWaffle seg = new ResumoRelatorio.SegmentoWaffle();
                seg.nome = item.nome;
                seg.corHex = item.corHex;
                seg.quantidade = item.quantidade;
                seg.percentual = 0.0;
                seg.quadrados = 0;
                resultado.add(seg);
            }
            return resultado;
        }

        int n = itens.size();
        double[] exatos = new double[n];
        int[] bases = new int[n];
        double[] restos = new double[n];
        int somaBases = 0;

        for (int i = 0; i < n; i++) {
            double v = Math.max(0.0, itens.get(i).valor);
            exatos[i] = (v / total) * 100.0;
            bases[i] = (int) Math.floor(exatos[i]);
            restos[i] = exatos[i] - bases[i];
            somaBases += bases[i];
        }

        int faltam = 100 - somaBases;
        List<Integer> ordem = new ArrayList<>();
        for (int i = 0; i < n; i++) ordem.add(i);
        ordem.sort((a, b) -> {
            int cmp = Double.compare(restos[b], restos[a]);
            return cmp != 0 ? cmp : Double.compare(exatos[b], exatos[a]);
        });

        for (int i = 0; i < faltam && i < ordem.size(); i++) {
            bases[ordem.get(i)]++;
        }

        for (int i = 0; i < n; i++) {
            ItemWaffleInput item = itens.get(i);
            ResumoRelatorio.SegmentoWaffle seg = new ResumoRelatorio.SegmentoWaffle();
            seg.nome = item.nome;
            seg.corHex = item.corHex;
            seg.quantidade = item.quantidade;
            seg.percentual = arredondar1(exatos[i]);
            seg.quadrados = bases[i];
            resultado.add(seg);
        }
        return resultado;
    }

    private static double somarMinutosUniao(List<Intervalo> intervalos) {
        if (intervalos.isEmpty()) return 0.0;
        List<Intervalo> ordenados = new ArrayList<>(intervalos);
        ordenados.sort(Comparator.comparing(i -> i.inicio));

        LocalDateTime atualInicio = ordenados.get(0).inicio;
        LocalDateTime atualFim = ordenados.get(0).fim;
        double somaSegundos = 0.0;

        for (int i = 1; i < ordenados.size(); i++) {
            Intervalo prox = ordenados.get(i);
            if (!prox.inicio.isAfter(atualFim)) {
                if (prox.fim.isAfter(atualFim)) {
                    atualFim = prox.fim;
                }
            } else {
                somaSegundos += Math.max(0, Duration.between(atualInicio, atualFim).toSeconds());
                atualInicio = prox.inicio;
                atualFim = prox.fim;
            }
        }
        somaSegundos += Math.max(0, Duration.between(atualInicio, atualFim).toSeconds());
        return somaSegundos / 60.0;
    }

    private static JsonNode encontrarAlertasDaMaquina(JsonNode alertasJson, String idNorm) {
        if (alertasJson == null) return null;
        JsonNode maquinas = alertasJson.path("AlertasDias").path("maquinas");
        if (!maquinas.isArray()) return null;
        for (JsonNode maq : maquinas) {
            if (InstanciaInfo.normalizarIdentificador(texto(maq, "uuid")).equals(idNorm)) {
                return maq.path("alertas");
            }
        }
        return null;
    }

    private static ResumoRelatorio.FichaTecnica extrairFichaTecnica(JsonNode atualJson) {
        if (atualJson == null || !atualJson.has("maquina")) return null;
        ResumoRelatorio.FichaTecnica f = new ResumoRelatorio.FichaTecnica();
        f.os = textoNulo(atualJson.path("maquina"), "os");
        f.vcpus = inteiroNulo(atualJson.path("cpu").path("atual"), "nucleos_logicos");
        f.ramTotalGb = decimalNulo(atualJson.path("ram").path("atual"), "total_gb");
        f.discoTotalGb = decimalNulo(atualJson.path("disco").path("atual"), "total_gb");
        f.usoAtualCpu = decimalNulo(atualJson.path("cpu").path("atual"), "uso_percent");
        f.usoAtualRam = decimalNulo(atualJson.path("ram").path("atual"), "uso_percent");
        f.usoAtualDisco = decimalNulo(atualJson.path("disco").path("atual"), "uso_percent");
        return f;
    }

    private static ResumoRelatorio.FinanceiroMensal extrairFinanceiroMes(JsonNode pricingJson, String idNorm, YearMonth mes) {
        if (pricingJson == null || !pricingJson.path("instancias").isArray()) return null;
        JsonNode entrada = null;
        for (JsonNode inst : pricingJson.path("instancias")) {
            if (InstanciaInfo.normalizarIdentificador(texto(inst, "instancia")).equals(idNorm)) {
                entrada = inst;
                break;
            }
        }
        if (entrada == null || !entrada.path("historico_precos").isArray()) return null;

        LocalDate inicio = mes.atDay(1);
        LocalDate fim = mes.atEndOfMonth();
        int dias = 0;
        double impactoTotal = 0.0;
        double downtimeMin = 0.0;
        Double custoMensalRef = null;

        for (JsonNode reg : entrada.path("historico_precos")) {
            String dataStr = texto(reg, "date");
            if (dataStr.isEmpty()) continue;
            try {
                LocalDate dt = LocalDate.parse(dataStr);
                if (dt.isBefore(inicio) || dt.isAfter(fim)) continue;
                dias++;
                JsonNode costs = reg.path("costs");
                JsonNode info = reg.path("info");
                impactoTotal += costs.path("total_estimated_downtime_cost").asDouble(0.0);
                downtimeMin += info.path("downtime_minutes").asDouble(0.0);
                if (costs.has("monthly_cost") && !costs.get("monthly_cost").isNull()) {
                    custoMensalRef = costs.get("monthly_cost").asDouble();
                }
            } catch (Exception ignored) {
                // Ignora registro de data malformado
            }
        }
        if (dias == 0) return null;

        ResumoRelatorio.FinanceiroMensal fin = new ResumoRelatorio.FinanceiroMensal();
        fin.diasApurados = dias;
        fin.custoMensalEstimado = custoMensalRef != null ? arredondar2(custoMensalRef) : null;
        fin.impactoTotalDowntime = arredondar2(impactoTotal);
        fin.downtimeMinutos = arredondar1(downtimeMin);
        return fin;
    }

    public static LocalDateTime parseDataAlerta(String texto) {
        if (texto == null || texto.isBlank()) return null;
        String limpo = texto.trim();
        try {
            return LocalDateTime.parse(limpo, FMT_ISO_ESPACO);
        } catch (Exception ignored) { }
        try {
            return LocalDateTime.parse(limpo, FMT_ISO_ESPACO_MIN);
        } catch (Exception ignored) { }
        try {
            return LocalDateTime.parse(limpo);
        } catch (Exception ignored) { }
        try {
            return OffsetDateTime.parse(limpo).toLocalDateTime();
        } catch (Exception ignored) { }
        return null;
    }

    public static String formatarDuracao(double minutos) {
        long total = Math.max(0, Math.round(minutos));
        if (total < 1) return "< 1 min";
        if (total < 60) return total + " min";
        long horas = total / 60;
        long resto = total % 60;
        if (horas < 24) {
            return resto > 0 ? horas + "h " + resto + "min" : horas + "h";
        }
        long dias = horas / 24;
        long horasResto = horas % 24;
        return horasResto > 0 ? dias + "d " + horasResto + "h" : dias + "d";
    }

    private static double arredondar1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    private static double arredondar2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static String texto(JsonNode node, String campo) {
        if (node == null || !node.has(campo) || node.get(campo).isNull()) return "";
        return node.get(campo).asText("").trim();
    }

    private static String textoNulo(JsonNode node, String campo) {
        String s = texto(node, campo);
        return s.isEmpty() ? null : s;
    }

    private static Integer inteiroNulo(JsonNode node, String campo) {
        if (node == null || !node.has(campo) || node.get(campo).isNull()) return null;
        return node.get(campo).asInt();
    }

    private static Double decimalNulo(JsonNode node, String campo) {
        if (node == null || !node.has(campo) || node.get(campo).isNull()) return null;
        return node.get(campo).asDouble();
    }
}
