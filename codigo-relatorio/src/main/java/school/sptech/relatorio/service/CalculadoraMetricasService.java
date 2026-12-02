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
 * Consolida todas as métricas do mês fechado para TODOS os servidores de uma empresa:
 *  - Farol geral da frota + distribuição de servidores + 5 mini-faróis (CPU, RAM, Disco, Rede, Downtime)
 *  - Downtime acumulado via POSSIVEL_DOWNTIME (alertas.json) sem contaminar CPU
 *  - Ranking Top 5 instâncias com mais alertas totalizados
 *  - Relação Downtime x Perdas Financeiras em US$ alinhada às fórmulas de TrackCommerce-Captura/pricing.py
 *  - 2 Waffles 10x10 (100 quadrados exatos via Método dos Maiores Restos)
 *  - Síntese executiva (Gestor) + Anexo operacional de incidentes
 */
public class CalculadoraMetricasService {

    private static final DateTimeFormatter FMT_DATA_BR = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter FMT_DATA_HORA_BR = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final DateTimeFormatter FMT_DATA_HORA_SEG_BR = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");
    private static final DateTimeFormatter FMT_ISO_ESPACO = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter FMT_ISO_ESPACO_MIN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    // Constantes paramétricas idênticas ao TrackCommerce-Captura/pricing.py
    private static final double HOURS_PER_MONTH = 730.0;
    private static final double FALLBACK_PER_VCPU_HOUR = 0.02;
    private static final double FALLBACK_PER_GB_RAM_HOUR = 0.005;
    private static final double FALLBACK_PER_GB_DISK_MONTH = 0.01;

    private static final String[] MESES_PT = {
            "Janeiro", "Fevereiro", "Março", "Abril", "Maio", "Junho",
            "Julho", "Agosto", "Setembro", "Outubro", "Novembro", "Dezembro"
    };

    private static final Pattern PAT_DOWNTIME = Pattern.compile("downtime|inst[aâ]ncia|indispon");
    private static final Pattern PAT_REDE = Pattern.compile("rede|lat[eê]ncia|conex|download|upload|globalping");
    private static final Pattern PAT_DISCO = Pattern.compile("disco|armazenamento|leitura|escrita|\\bhd\\b|\\bssd\\b|iops");
    private static final Pattern PAT_RAM = Pattern.compile("\\bram\\b|mem[oó]ria|swap");
    private static final Pattern PAT_CPU = Pattern.compile("cpu|processamento|\\bload\\b");

    private static final String[][] CATEGORIAS = {
            {"cpu", "Processamento (CPU)", "#b91c1c"},
            {"ram", "Memória RAM", "#b45309"},
            {"disco", "Armazenamento (Disco)", "#1d4ed8"},
            {"rede", "Rede / Conexões", "#15803d"},
            {"downtime", "Quedas / Indisponibilidade", "#6b21a8"}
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

    private static class PricingMesInstancia {
        int dias;
        Double monthlyCostUsd;
        Double hourlyCostUsd;
        double custoInfraDowntimeUsd;
        double prejuizoDowntimeUsd;
        double downtimePricingMin;
        double somaEstablished;
        int qtdEstablished;
        Double rateUsedUsd;
        String tipoEc2;
    }

    public ResumoRelatorio calcularEmpresaMesFechado(String idEmpresa,
                                                     String nomeEmpresa,
                                                     List<InstanciaInfo> instancias,
                                                     YearMonth mes,
                                                     JsonNode alertasJson,
                                                     Map<String, JsonNode> atualPorIdCanonico,
                                                     JsonNode pricingJson,
                                                     LocalDateTime emitidoEm) {
        LocalDateTime inicioJanela = mes.atDay(1).atStartOfDay();
        LocalDateTime fimJanela = mes.atEndOfMonth().atTime(23, 59, 59);
        LocalDateTime meioJanela = mes.atDay(15).atTime(23, 59, 59);
        double totalMinutosMesPorServidor = mes.lengthOfMonth() * 24.0 * 60.0;

        Map<String, StatsInterno> statsGlobalComp = new LinkedHashMap<>();
        for (String[] cat : CATEGORIAS) {
            StatsInterno st = new StatsInterno();
            st.chave = cat[0];
            st.nome = cat[1];
            st.corHex = cat[2];
            statsGlobalComp.put(cat[0], st);
        }

        List<IncidenteOrdenavel> todosIncidentes = new ArrayList<>();
        List<ResumoRelatorio.ServidorResumo> resumosServidores = new ArrayList<>();
        Map<String, Integer> contagemPorDia = new HashMap<>();

        int alertasPrimeiraQuinzena = 0;
        int alertasSegundaQuinzena = 0;
        double somaDuracaoEncerradosMin = 0.0;
        int qtdEncerrados = 0;
        int abertosCriticosGlobal = 0;
        int totalQuedasDowntimeGlobal = 0;
        int servidoresComDowntime = 0;
        double downtimeTotalMinGlobal = 0.0;

        double somaMinEstavelFrota = 0.0;
        double somaMinAvisoFrota = 0.0;
        double somaMinCriticoOuDowntimeFrota = 0.0;

        int servidoresEstaveis = 0;
        int servidoresAtencao = 0;
        int servidoresCriticos = 0;

        double custoMensalFrotaUsd = 0.0;
        double custoInfraDowntimeFrotaUsd = 0.0;
        double prejuizoDowntimeFrotaUsd = 0.0;
        double impactoTotalFrotaUsd = 0.0;
        double somaAvgEstFrota = 0.0;
        int qtdComEstablished = 0;
        int instanciasComPricing = 0;
        int diasPricingTotal = 0;
        boolean usouFallbackFormula = false;

        IncidenteOrdenavel maiorIncidente = null;

        for (InstanciaInfo inst : instancias) {
            String idNorm = inst.getIdentificadorCanonico();
            JsonNode alertasBrutos = encontrarAlertasDaMaquina(alertasJson, idNorm);
            JsonNode atualNode = atualPorIdCanonico != null ? atualPorIdCanonico.get(idNorm) : null;
            PricingMesInstancia pricingInst = extrairPricingInstanciaMes(pricingJson, idNorm, mes);

            List<Intervalo> intervalosTodos = new ArrayList<>();
            List<Intervalo> intervalosCriticos = new ArrayList<>();
            List<Intervalo> intervalosDowntime = new ArrayList<>();

            int srvTotal = 0;
            int srvCriticos = 0;
            int srvAvisos = 0;
            int srvAbertos = 0;
            int srvAbertosCriticos = 0;
            int srvQtdDowntime = 0;

            if (alertasBrutos != null && alertasBrutos.isArray()) {
                for (JsonNode item : alertasBrutos) {
                    LocalDateTime dtInicio = parseDataAlerta(texto(item, "DataInicioAlerta"));
                    if (dtInicio == null) continue;
                    LocalDateTime dtFim = parseDataAlerta(texto(item, "DataFimAlerta"));
                    boolean emAberto = (dtFim == null);
                    LocalDateTime fimReal = emAberto ? fimJanela : dtFim;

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
                    boolean ehDowntime = "POSSIVEL_DOWNTIME".equals(tipoRaw) || "instancia".equalsIgnoreCase(compRaw);
                    String categoria = ehDowntime ? "downtime" : categorizarComponente(compRaw);
                    boolean ehCritico = ehDowntime || "CRITICO".equals(tipoRaw) || "CRÍTICO".equals(tipoRaw);

                    srvTotal++;
                    if (ehCritico) srvCriticos++;
                    else srvAvisos++;
                    if (emAberto) srvAbertos++;
                    if (emAberto && ehCritico) {
                        srvAbertosCriticos++;
                        abertosCriticosGlobal++;
                    }
                    if (ehDowntime) {
                        srvQtdDowntime++;
                        totalQuedasDowntimeGlobal++;
                    }

                    StatsInterno st = statsGlobalComp.get(categoria);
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
                    if (ehDowntime) {
                        intervalosDowntime.add(new Intervalo(inicioRecorte, fimRecorte));
                    }

                    if (!emAberto) {
                        somaDuracaoEncerradosMin += duracaoRealMin;
                        qtdEncerrados++;
                    }

                    if (!dtInicio.isAfter(meioJanela)) alertasPrimeiraQuinzena++;
                    else alertasSegundaQuinzena++;

                    String diaChave = dtInicio.format(FMT_DATA_BR);
                    contagemPorDia.put(diaChave, contagemPorDia.getOrDefault(diaChave, 0) + 1);

                    ResumoRelatorio.IncidenteResumo inc = new ResumoRelatorio.IncidenteResumo();
                    inc.servidor = inst.getNome();
                    inc.dataInicio = dtInicio.format(FMT_DATA_HORA_SEG_BR);
                    inc.duracaoTexto = emAberto
                            ? formatarDuracao(duracaoRealMin) + " (aberto)"
                            : formatarDuracao(duracaoRealMin);
                    inc.componente = ehDowntime ? "Servidor (Queda)" : (compRaw.isEmpty() ? st.nome : compRaw);
                    inc.tipo = derivarTipoAlerta(compRaw, tipoRaw);
                    inc.severidade = ehDowntime ? "Downtime" : (ehCritico ? "Crítico" : "Aviso");
                    inc.status = emAberto ? "Pendente" : "Resolvido";
                    String jira = texto(item, "chaveJira");
                    inc.chaveJira = jira.isEmpty() ? "-" : jira;
                    inc.ehDowntime = ehDowntime;

                    IncidenteOrdenavel ord = new IncidenteOrdenavel(inc, dtInicio, duracaoRealMin);
                    if (maiorIncidente == null || duracaoRealMin > maiorIncidente.duracaoMin) {
                        maiorIncidente = ord;
                    }
                    todosIncidentes.add(ord);
                }
            }

            // Tempo operacional desta instância no mês (união de intervalos)
            double srvMinDowntimeAlertas = Math.min(totalMinutosMesPorServidor, somarMinutosUniao(intervalosDowntime));
            double srvMinCritico = Math.min(totalMinutosMesPorServidor, somarMinutosUniao(intervalosCriticos));
            double srvMinQualquer = Math.min(totalMinutosMesPorServidor, somarMinutosUniao(intervalosTodos));
            double srvMinAviso = Math.max(0.0, srvMinQualquer - srvMinCritico);
            double srvMinEstavel = Math.max(0.0, totalMinutosMesPorServidor - srvMinQualquer);

            // Se pricing_history tiver mais downtime apurado que alertas.json, usa o maior valor consolidado
            double srvDowntimeFinalMin = srvMinDowntimeAlertas;
            if (pricingInst != null && pricingInst.downtimePricingMin > srvDowntimeFinalMin) {
                srvDowntimeFinalMin = Math.min(totalMinutosMesPorServidor, pricingInst.downtimePricingMin);
            }

            if (srvDowntimeFinalMin > 0 || srvQtdDowntime > 0) {
                servidoresComDowntime++;
                downtimeTotalMinGlobal += srvDowntimeFinalMin;
            }

            somaMinEstavelFrota += srvMinEstavel;
            somaMinAvisoFrota += srvMinAviso;
            somaMinCriticoOuDowntimeFrota += Math.max(srvMinCritico, srvDowntimeFinalMin);

            double srvDispPct = arredondar1(((totalMinutosMesPorServidor - srvDowntimeFinalMin) / totalMinutosMesPorServidor) * 100.0);
            String[] farolSrv = classificarFarolServidor(srvTotal, srvCriticos, srvAbertos, srvAbertosCriticos, srvQtdDowntime, srvDispPct);
            if ("vermelho".equals(farolSrv[0])) servidoresCriticos++;
            else if ("amarelo".equals(farolSrv[0])) servidoresAtencao++;
            else servidoresEstaveis++;

            // Cruzamento Financeiro (US$ — fórmula oficial do TrackCommerce-Captura/pricing.py)
            ResumoRelatorio.ServidorResumo sr = new ResumoRelatorio.ServidorResumo();
            sr.nome = inst.getNome();
            sr.identificador = inst.getIdentificador();
            sr.specsResumo = montarSpecsResumo(atualNode, pricingInst);
            sr.farolCor = farolSrv[0];
            sr.farolStatus = farolSrv[1];
            sr.totalAlertas = srvTotal;
            sr.criticos = srvCriticos;
            sr.avisos = srvAvisos;
            sr.abertos = srvAbertos;
            sr.qtdDowntime = srvQtdDowntime;
            sr.downtimeMin = arredondar1(srvDowntimeFinalMin);
            sr.downtimeTexto = srvDowntimeFinalMin > 0 ? formatarDuracao(srvDowntimeFinalMin) : "0 min";
            sr.disponibilidadePct = srvDispPct;

            calcularFinanceiroServidor(sr, inst, atualNode, pricingInst);
            if (pricingInst != null && pricingInst.dias > 0) {
                instanciasComPricing++;
                diasPricingTotal += pricingInst.dias;
            }
            if ("Fórmula pricing.py (fallback)".equals(sr.origemFinanceira)) {
                usouFallbackFormula = true;
            }

            custoMensalFrotaUsd += sr.custoMensalUsd;
            custoInfraDowntimeFrotaUsd += sr.custoInfraDowntimeUsd;
            prejuizoDowntimeFrotaUsd += sr.prejuizoDowntimeUsd;
            impactoTotalFrotaUsd += sr.impactoTotalUsd;
            if (sr.avgEstablished > 0) {
                somaAvgEstFrota += sr.avgEstablished;
                qtdComEstablished++;
            }

            resumosServidores.add(sr);
        }

        // Ordenar incidentes: downtime primeiro (mais recentes), depois críticos (mais recentes), depois demais
        todosIncidentes.sort(Comparator
                .comparing((IncidenteOrdenavel i) -> i.resumo.ehDowntime).reversed()
                .thenComparing(i -> "Crítico".equals(i.resumo.severidade), Comparator.reverseOrder())
                .thenComparing(i -> i.inicio, Comparator.reverseOrder()));

        int totalAlertas = todosIncidentes.size();
        int criticos = 0;
        int abertos = 0;
        for (IncidenteOrdenavel inc : todosIncidentes) {
            if ("Crítico".equals(inc.resumo.severidade) || inc.resumo.ehDowntime) criticos++;
            if (!"Resolvido".equals(inc.resumo.status)) abertos++;
        }
        int avisos = totalAlertas - criticos;
        int resolvidos = totalAlertas - abertos;

        // Top 5 instâncias com mais alertas totalizados
        List<ResumoRelatorio.ServidorResumo> ordenadoAlertas = new ArrayList<>(resumosServidores);
        ordenadoAlertas.sort(Comparator
                .comparingInt((ResumoRelatorio.ServidorResumo s) -> s.totalAlertas).reversed()
                .thenComparingInt(s -> s.criticos).reversed()
                .thenComparingDouble(s -> s.downtimeMin).reversed()
                .thenComparing(s -> s.nome, String.CASE_INSENSITIVE_ORDER));

        List<ResumoRelatorio.ServidorResumo> top5 = new ArrayList<>();
        int somaAlertasTop5 = 0;
        int limiteTop5 = Math.min(5, ordenadoAlertas.size());
        for (int i = 0; i < limiteTop5; i++) {
            ResumoRelatorio.ServidorResumo item = ordenadoAlertas.get(i);
            item.posicaoRanking = i + 1;
            top5.add(item);
            somaAlertasTop5 += item.totalAlertas;
        }
        double concentracaoTop5Pct = totalAlertas > 0 ? arredondar1((somaAlertasTop5 * 100.0) / totalAlertas) : 0.0;

        // Lista financeira por servidor (ordenada por maior impacto financeiro -> maior downtime -> custo mensal)
        List<ResumoRelatorio.ServidorResumo> ordenadoFinanceiro = new ArrayList<>(resumosServidores);
        ordenadoFinanceiro.sort(Comparator
                .comparingDouble((ResumoRelatorio.ServidorResumo s) -> s.impactoTotalUsd).reversed()
                .thenComparingDouble(s -> s.downtimeMin).reversed()
                .thenComparingDouble(s -> s.custoMensalUsd).reversed()
                .thenComparing(s -> s.nome, String.CASE_INSENSITIVE_ORDER));

        // Estatísticas globais por componente (incluindo Downtime separado)
        int reincidentesTotal = 0;
        List<ResumoRelatorio.ComponenteStats> componentes = new ArrayList<>();
        for (StatsInterno st : statsGlobalComp.values()) {
            if (st.total > 1) reincidentesTotal += st.total;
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

        double totalMinFrota = Math.max(1.0, instancias.size() * totalMinutosMesPorServidor);
        double dispMediaPct = arredondar1(((totalMinFrota - downtimeTotalMinGlobal) / totalMinFrota) * 100.0);
        double taxaResolucaoPct = totalAlertas > 0 ? arredondar1((resolvidos * 100.0) / totalAlertas) : 100.0;
        double taxaReincidenciaPct = totalAlertas > 0 ? arredondar1((reincidentesTotal * 100.0) / totalAlertas) : 0.0;
        String mttrTexto = qtdEncerrados > 0
                ? formatarDuracao(somaDuracaoEncerradosMin / qtdEncerrados)
                : "N/A";

        // Tendência no mês (2ª quinzena vs 1ª quinzena)
        String tendenciaDirecao = "estavel";
        String tendenciaTitulo = "Estável";
        String tendenciaTexto = "ritmo semelhante entre a 1ª e a 2ª metade do mês";
        if (alertasPrimeiraQuinzena == 0 && alertasSegundaQuinzena == 0) {
            tendenciaTitulo = "Sem alertas";
            tendenciaTexto = "sem ocorrências na 1ª e na 2ª metade do mês";
        } else if (alertasPrimeiraQuinzena == 0) {
            tendenciaDirecao = "piora";
            tendenciaTitulo = "Aumento";
            tendenciaTexto = alertasSegundaQuinzena + " alerta(s) concentrado(s) na 2ª metade do mês";
        } else {
            int varPct = (int) Math.round(((alertasSegundaQuinzena - alertasPrimeiraQuinzena) * 100.0) / alertasPrimeiraQuinzena);
            if (varPct <= -10) {
                tendenciaDirecao = "melhora";
                tendenciaTitulo = "Melhora (" + varPct + "%)";
                tendenciaTexto = "queda de alertas na 2ª metade vs. 1ª metade do mês";
            } else if (varPct >= 10) {
                tendenciaDirecao = "piora";
                tendenciaTitulo = "Aumento (+" + varPct + "%)";
                tendenciaTexto = "alta de alertas na 2ª metade vs. 1ª metade do mês";
            }
        }

        String[] farolGeral = classificarFarolEmpresa(
                servidoresCriticos, servidoresAtencao, totalQuedasDowntimeGlobal,
                abertosCriticosGlobal, totalAlertas, dispMediaPct);

        // Waffle W1: Distribuição de alertas por categoria (100 quadrados)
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
                if (cs.total > 0 || !"downtime".equals(cs.chave)) {
                    entradasW1.add(new ItemWaffleInput(cs.nome, cs.corHex, cs.total, cs.total));
                }
            }
            waffleComp = distribuir100Quadrados(entradasW1);
        }

        // Waffle W2: Saúde do tempo agregado da frota no mês (100 quadrados)
        List<ResumoRelatorio.SegmentoWaffle> waffleTempo = distribuir100Quadrados(List.of(
                new ItemWaffleInput("Operação Estável", "#15803d", null, somaMinEstavelFrota),
                new ItemWaffleInput("Em Aviso / Moderado", "#b45309", null, somaMinAvisoFrota),
                new ItemWaffleInput("Crítico ou Downtime", "#b91c1c", null, somaMinCriticoOuDowntimeFrota)
        ));

        // Financeiro consolidado da empresa
        ResumoRelatorio.FinanceiroEmpresa fin = new ResumoRelatorio.FinanceiroEmpresa();
        fin.possuiDados = (custoMensalFrotaUsd > 0 || impactoTotalFrotaUsd > 0 || instanciasComPricing > 0);
        fin.instanciasApuradas = instancias.size();
        fin.diasPricingApurados = diasPricingTotal;
        fin.custoMensalFrotaUsd = arredondar2(custoMensalFrotaUsd);
        fin.custoInfraDowntimeUsd = arredondar2(custoInfraDowntimeFrotaUsd);
        fin.prejuizoDowntimeUsd = arredondar2(prejuizoDowntimeFrotaUsd);
        fin.impactoTotalUsd = arredondar2(impactoTotalFrotaUsd);
        fin.pctImpactoSobreCustoMensal = custoMensalFrotaUsd > 0
                ? arredondar1((impactoTotalFrotaUsd * 100.0) / custoMensalFrotaUsd)
                : 0.0;
        fin.avgEstablishedFrota = qtdComEstablished > 0 ? arredondar1(somaAvgEstFrota / qtdComEstablished) : 0.0;
        if (instanciasComPricing > 0 && usouFallbackFormula) {
            fin.baseCalculoTexto = "Base híbrida: utiliza o histórico diário de custos e quedas de cada servidor, complementado pela estimativa de capacidade (vCPU, RAM e disco) onde não houve registro diário.";
        } else if (instanciasComPricing > 0) {
            fin.baseCalculoTexto = "Base: histórico diário de custos dos servidores em nuvem, tempo indisponível, média de conexões ativas e valor configurado por conexão.";
        } else {
            fin.baseCalculoTexto = "Base estimada a partir das especificações dos servidores (vCPU, RAM e disco), tempo indisponível registrado, conexões ativas e valor configurado por conexão.";
        }

        // Síntese executiva focada no Gestor (Geraldo)
        List<String> destaques = new ArrayList<>();
        List<String> recomendacoes = new ArrayList<>();
        montarSinteseExecutiva(
                destaques, recomendacoes, totalAlertas, instancias.size(),
                top5, concentracaoTop5Pct, downtimeTotalMinGlobal, totalQuedasDowntimeGlobal,
                servidoresComDowntime, fin, contagemPorDia, maiorIncidente, abertos, tendenciaDirecao, componentes);

        ResumoRelatorio r = new ResumoRelatorio();
        r.idEmpresa = idEmpresa;
        r.empresa = nomeEmpresa;
        r.mesCodigo = mes.toString();
        r.mesRotulo = formatarMesRotulo(mes);
        r.periodoInicio = inicioJanela.format(FMT_DATA_BR);
        r.periodoFim = fimJanela.format(FMT_DATA_BR);
        r.emitidoEm = (emitidoEm != null ? emitidoEm : LocalDateTime.now()).format(FMT_DATA_HORA_BR);

        r.totalServidores = instancias.size();
        r.servidoresEstaveis = servidoresEstaveis;
        r.servidoresAtencao = servidoresAtencao;
        r.servidoresCriticos = servidoresCriticos;

        r.farolCor = farolGeral[0];
        r.farolStatus = farolGeral[1];
        r.farolResumo = farolGeral[2];

        r.disponibilidadeMediaPct = dispMediaPct;
        r.downtimeTotalMin = arredondar1(downtimeTotalMinGlobal);
        r.downtimeTotalTexto = downtimeTotalMinGlobal > 0 ? formatarDuracao(downtimeTotalMinGlobal) : "0 min";
        r.totalQuedasDowntime = totalQuedasDowntimeGlobal;
        r.servidoresComDowntime = servidoresComDowntime;

        r.totalAlertas = totalAlertas;
        r.criticos = criticos;
        r.avisos = avisos;
        r.abertos = abertos;
        r.resolvidos = resolvidos;
        r.taxaResolucaoPct = taxaResolucaoPct;
        r.taxaReincidenciaPct = taxaReincidenciaPct;
        r.tempoMedioNormalizacaoTexto = mttrTexto;
        r.tendenciaDirecao = tendenciaDirecao;
        r.tendenciaTitulo = tendenciaTitulo;
        r.tendenciaTexto = tendenciaTexto;

        r.componentes = componentes;
        r.waffleComponentes = waffleComp;
        r.waffleTempo = waffleTempo;
        r.semAlertas = (totalAlertas == 0);
        r.financeiro = fin;
        r.top5Servidores = top5;
        r.concentracaoTop5Pct = concentracaoTop5Pct;
        r.servidoresFinanceiro = ordenadoFinanceiro;
        r.destaques = destaques;
        r.recomendacoes = recomendacoes;

        List<ResumoRelatorio.IncidenteResumo> incidentesLimitados = new ArrayList<>();
        int limInc = Math.min(40, todosIncidentes.size());
        for (int i = 0; i < limInc; i++) {
            incidentesLimitados.add(todosIncidentes.get(i).resumo);
        }
        r.incidentes = incidentesLimitados;
        return r;
    }

    /**
     * Aplica o modelo financeiro oficial de TrackCommerce-Captura/pricing.py (em US$):
     *  - custo_mensal = monthly_cost (pricing_history) ou estimativa paramétrica (vCPU/RAM/Disco)
     *  - custo_infra_downtime = (hourly_cost / 60) * downtime_min
     *  - prejuizo_downtime = downtime_min * valor_por_established * qtd_media_established
     *  - impacto_total = prejuizo_downtime + custo_infra_downtime (quando ambos aplicáveis)
     */
    private void calcularFinanceiroServidor(ResumoRelatorio.ServidorResumo sr,
                                            InstanciaInfo inst,
                                            JsonNode atualNode,
                                            PricingMesInstancia pricingInst) {
        double monthlyCost;
        double hourlyCost;
        double avgEst;
        Double taxaEst = inst.getValorPorEstablished();

        if (pricingInst != null && pricingInst.dias > 0) {
            monthlyCost = pricingInst.monthlyCostUsd != null ? pricingInst.monthlyCostUsd : estimarCustoMensalParametrico(atualNode);
            hourlyCost = pricingInst.hourlyCostUsd != null ? pricingInst.hourlyCostUsd : (monthlyCost / HOURS_PER_MONTH);
            avgEst = pricingInst.qtdEstablished > 0
                    ? (pricingInst.somaEstablished / pricingInst.qtdEstablished)
                    : extrairEstablishedAtual(atualNode);
            if (taxaEst == null && pricingInst.rateUsedUsd != null) {
                taxaEst = pricingInst.rateUsedUsd;
            }

            double custoInfraDown = pricingInst.custoInfraDowntimeUsd;
            double prejuizoDown = pricingInst.prejuizoDowntimeUsd;

            // Se o alertas.json registrou mais downtime do que o pricing_history apurou, completa com a fórmula oficial do pricing.py
            if (sr.downtimeMin > pricingInst.downtimePricingMin + 0.5) {
                double deltaMin = sr.downtimeMin - pricingInst.downtimePricingMin;
                double costPerMin = hourlyCost / 60.0;
                custoInfraDown += costPerMin * deltaMin;
                if (taxaEst != null && taxaEst > 0 && avgEst > 0) {
                    prejuizoDown += deltaMin * taxaEst * avgEst;
                }
            }

            sr.custoMensalUsd = arredondar2(monthlyCost);
            sr.custoInfraDowntimeUsd = arredondar2(custoInfraDown);
            sr.prejuizoDowntimeUsd = arredondar2(prejuizoDown);
            sr.impactoTotalUsd = arredondar2(prejuizoDown + custoInfraDown);
            sr.avgEstablished = arredondar1(avgEst);
            sr.valorPorEstablishedUsd = taxaEst;
            sr.origemFinanceira = "pricing_history.json";
        } else {
            monthlyCost = estimarCustoMensalParametrico(atualNode);
            hourlyCost = monthlyCost / HOURS_PER_MONTH;
            avgEst = extrairEstablishedAtual(atualNode);
            double costPerMin = hourlyCost / 60.0;
            double custoInfraDown = costPerMin * sr.downtimeMin;
            double prejuizoDown = (taxaEst != null && taxaEst > 0 && avgEst > 0)
                    ? (sr.downtimeMin * taxaEst * avgEst)
                    : 0.0;

            sr.custoMensalUsd = arredondar2(monthlyCost);
            sr.custoInfraDowntimeUsd = arredondar2(custoInfraDown);
            sr.prejuizoDowntimeUsd = arredondar2(prejuizoDown);
            sr.impactoTotalUsd = arredondar2(prejuizoDown + custoInfraDown);
            sr.avgEstablished = arredondar1(avgEst);
            sr.valorPorEstablishedUsd = taxaEst;
            sr.origemFinanceira = "Fórmula pricing.py (fallback)";
        }
    }

    private PricingMesInstancia extrairPricingInstanciaMes(JsonNode pricingJson, String idNorm, YearMonth mes) {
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
        PricingMesInstancia acc = new PricingMesInstancia();

        for (JsonNode reg : entrada.path("historico_precos")) {
            String dataStr = texto(reg, "date");
            if (dataStr.isEmpty()) continue;
            try {
                LocalDate dt = LocalDate.parse(dataStr);
                if (dt.isBefore(inicio) || dt.isAfter(fim)) continue;
                acc.dias++;

                JsonNode costs = reg.path("costs");
                JsonNode info = reg.path("info");

                if (costs.has("monthly_cost") && costs.get("monthly_cost").isNumber()) {
                    acc.monthlyCostUsd = costs.get("monthly_cost").asDouble();
                }
                if (costs.has("hourly_cost") && costs.get("hourly_cost").isNumber()) {
                    acc.hourlyCostUsd = costs.get("hourly_cost").asDouble();
                }

                // Suporta tanto campos novos do pricing.py quanto retrocompatibilidade
                double infraDown = primeiroNumero(costs, "custo_downtime_descontado", "infra_cost_during_downtime");
                double prejDown = primeiroNumero(costs, "prejuizo_downtime", "estimated_revenue_loss");
                double downMin = primeiroNumero(costs, "tempo_downtime_minutos", null);
                if (downMin == 0.0) {
                    downMin = primeiroNumero(info, "tempo_downtime_minutos", "downtime_minutes");
                }
                double est = primeiroNumero(costs, "qtd_media_established", null);
                if (est == 0.0) {
                    est = primeiroNumero(info, "qtd_media_established", "avg_established");
                }

                acc.custoInfraDowntimeUsd += infraDown;
                acc.prejuizoDowntimeUsd += prejDown;
                acc.downtimePricingMin += downMin;
                if (est > 0) {
                    acc.somaEstablished += est;
                    acc.qtdEstablished++;
                }
                if (reg.has("rate_used") && reg.get("rate_used").isNumber()) {
                    acc.rateUsedUsd = reg.get("rate_used").asDouble();
                }
                String tipo = texto(info, "ec2_instance_type");
                if (!tipo.isEmpty()) acc.tipoEc2 = tipo;
            } catch (Exception ignored) {
                // Ignora registro com data inválida
            }
        }
        return acc.dias > 0 ? acc : null;
    }

    private double estimarCustoMensalParametrico(JsonNode atualNode) {
        if (atualNode == null) return 0.0;
        JsonNode infra = atualNode.path("infra");
        if (infra.has("declared_monthly_cost") && infra.get("declared_monthly_cost").isNumber()) {
            return infra.get("declared_monthly_cost").asDouble();
        }
        double vcpus = primeiroNumero(infra, "vcpus", null);
        if (vcpus == 0.0) vcpus = primeiroNumero(atualNode.path("cpu").path("atual"), "nucleos_logicos", null);
        double ramGb = primeiroNumero(infra, "ram_gb", null);
        if (ramGb == 0.0) ramGb = primeiroNumero(atualNode.path("ram").path("atual"), "total_gb", null);
        double diskGb = primeiroNumero(infra, "disk_gb", null);
        if (diskGb == 0.0) diskGb = primeiroNumero(atualNode.path("disco").path("atual"), "total_gb", null);
        if (vcpus == 0.0 && ramGb == 0.0 && diskGb == 0.0) return 0.0;

        double hourly = (vcpus * FALLBACK_PER_VCPU_HOUR)
                + (ramGb * FALLBACK_PER_GB_RAM_HOUR)
                + ((diskGb * FALLBACK_PER_GB_DISK_MONTH) / HOURS_PER_MONTH);
        return hourly * HOURS_PER_MONTH;
    }

    private double extrairEstablishedAtual(JsonNode atualNode) {
        if (atualNode == null) return 0.0;
        JsonNode redeAtual = atualNode.path("rede").path("atual");
        double v = primeiroNumero(redeAtual, "established", "conexoes_established");
        if (v > 0) return v;
        return primeiroNumero(redeAtual.path("conexoes"), "established", null);
    }

    private String montarSpecsResumo(JsonNode atualNode, PricingMesInstancia pricingInst) {
        List<String> partes = new ArrayList<>();
        if (pricingInst != null && pricingInst.tipoEc2 != null && !pricingInst.tipoEc2.isBlank()) {
            partes.add(pricingInst.tipoEc2);
        }
        if (atualNode != null) {
            double vcpus = primeiroNumero(atualNode.path("cpu").path("atual"), "nucleos_logicos", null);
            double ram = primeiroNumero(atualNode.path("ram").path("atual"), "total_gb", null);
            if (vcpus > 0) partes.add(((int) vcpus) + " vCPU");
            if (ram > 0) partes.add(fmt1(ram) + " GB RAM");
        }
        return partes.isEmpty() ? "-" : String.join(" | ", partes);
    }

    private void montarSinteseExecutiva(List<String> destaques,
                                        List<String> recomendacoes,
                                        int totalAlertas,
                                        int totalServidores,
                                        List<ResumoRelatorio.ServidorResumo> top5,
                                        double concentracaoTop5Pct,
                                        double downtimeTotalMin,
                                        int totalQuedasDowntime,
                                        int servidoresComDowntime,
                                        ResumoRelatorio.FinanceiroEmpresa fin,
                                        Map<String, Integer> contagemPorDia,
                                        IncidenteOrdenavel maiorIncidente,
                                        int abertos,
                                        String tendenciaDirecao,
                                        List<ResumoRelatorio.ComponenteStats> componentes) {
        if (totalAlertas == 0 && downtimeTotalMin == 0) {
            destaques.add("Todos os " + totalServidores + " servidor(es) monitorados operaram sem alertas nem quedas durante todo o mês.");
            recomendacoes.add("Manter o acompanhamento mensal dos servidores e revisar a capacidade antes de campanhas com aumento de acessos.");
            return;
        }

        if (!top5.isEmpty() && top5.get(0).totalAlertas > 0) {
            ResumoRelatorio.ServidorResumo lider = top5.get(0);
            destaques.add("Servidor com maior volume de alertas: " + lider.nome + " (" + lider.totalAlertas
                    + " ocorrências, sendo " + lider.criticos + " críticas). Os " + top5.size()
                    + " servidores do ranking concentraram " + fmt1(concentracaoTop5Pct) + "% dos alertas da empresa.");
        }

        if (downtimeTotalMin > 0) {
            destaques.add("Tempo total fora do ar nos servidores da empresa: " + formatarDuracao(downtimeTotalMin)
                    + ", somando " + totalQuedasDowntime + " queda(s) em "
                    + servidoresComDowntime + " servidor(es).");
        } else {
            destaques.add("Nenhuma queda ou indisponibilidade foi registrada nos servidores da empresa durante o mês.");
        }

        if (fin.impactoTotalUsd > 0) {
            destaques.add("Impacto financeiro estimado pelas quedas: US$ " + fmt2(fin.impactoTotalUsd)
                    + " (US$ " + fmt2(fin.prejuizoDowntimeUsd) + " em perda estimada de receita + US$ "
                    + fmt2(fin.custoInfraDowntimeUsd) + " pagos por servidores parados).");
        }

        Map.Entry<String, Integer> diaPico = contagemPorDia.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .orElse(null);
        if (diaPico != null) {
            destaques.add("Dia com maior volume de alertas: " + diaPico.getKey() + ", com " + diaPico.getValue() + " ocorrência(s) registrada(s).");
        }

        if (maiorIncidente != null) {
            destaques.add("Ocorrência mais demorada do mês: " + maiorIncidente.resumo.servidor + " — "
                    + maiorIncidente.resumo.componente + " (" + maiorIncidente.resumo.duracaoTexto + ").");
        }

        // Recomendações em linguagem clara para o Gestor
        if (abertos > 0) {
            recomendacoes.add("Existem " + abertos + " alerta(s) ainda em aberto nos servidores — alinhar o atendimento e o encerramento com a equipe técnica de TI.");
        }
        if (downtimeTotalMin > 0) {
            recomendacoes.add("Avaliar medidas de continuidade (como servidor reserva ou distribuição de carga) para os servidores que saíram do ar, evitando novas paradas e perdas financeiras.");
        }
        if (!top5.isEmpty() && top5.get(0).totalAlertas >= 3) {
            recomendacoes.add("Verificar com a equipe de TI se o servidor '" + top5.get(0).nome
                    + "' (líder de alertas no mês) precisa de reforço de capacidade ou ajustes de uso.");
        }
        ResumoRelatorio.ComponenteStats topHardware = componentes.stream()
                .filter(c -> !"downtime".equals(c.chave))
                .max(Comparator.comparingInt(c -> c.total))
                .orElse(null);
        if (topHardware != null && topHardware.total >= 3) {
            switch (topHardware.chave) {
                case "ram" -> recomendacoes.add("Memória RAM concentrou a maioria dos alertas: avaliar aumento de memória ou otimização dos sistemas em execução.");
                case "cpu" -> recomendacoes.add("Processamento (CPU) concentrou a maioria dos alertas: verificar horários de pico de acesso e avaliar reforço de processamento.");
                case "disco" -> recomendacoes.add("Armazenamento (Disco) concentrou a maioria dos alertas: revisar limpeza de arquivos antigos e avaliar ampliação de espaço.");
                case "rede" -> recomendacoes.add("Rede concentrou a maioria dos alertas: acompanhar estabilidade da conexão e capacidade para atender acessos simultâneos.");
                default -> { }
            }
        }
        if ("piora".equals(tendenciaDirecao)) {
            recomendacoes.add("O volume de alertas cresceu na 2ª metade do mês — programar uma revisão preventiva com a equipe de TI antes do próximo período de maior movimento.");
        }
        if (recomendacoes.isEmpty()) {
            recomendacoes.add("Manter o acompanhamento mensal dos servidores e revisar a capacidade antes de campanhas com aumento de acessos.");
        }
    }

    public static String formatarMesRotulo(YearMonth mes) {
        return MESES_PT[mes.getMonthValue() - 1] + "/" + mes.getYear();
    }

    public static String categorizarComponente(String nomeComponente) {
        String txt = nomeComponente == null ? "" : nomeComponente.toLowerCase(Locale.ROOT);
        if (PAT_DOWNTIME.matcher(txt).find()) return "downtime";
        if (PAT_REDE.matcher(txt).find()) return "rede";
        if (PAT_DISCO.matcher(txt).find()) return "disco";
        if (PAT_RAM.matcher(txt).find()) return "ram";
        if (PAT_CPU.matcher(txt).find()) return "cpu";
        return "cpu";
    }

    private static String derivarTipoAlerta(String componente, String tipoUpper) {
        if ("POSSIVEL_DOWNTIME".equals(tipoUpper) || "instancia".equalsIgnoreCase(componente)) {
            return "Servidor indisponível / sem comunicação";
        }
        String comp = componente == null ? "" : componente.toLowerCase(Locale.ROOT);
        if (comp.contains("cpu") || comp.contains("processamento")) {
            return "CRITICO".equals(tipoUpper) || "CRÍTICO".equals(tipoUpper) ? "Sobrecarga de CPU" : "Pico de uso de CPU";
        }
        if (comp.contains("ram") || comp.contains("memória") || comp.contains("memoria")) {
            return "CRITICO".equals(tipoUpper) || "CRÍTICO".equals(tipoUpper) ? "Uso crítico de RAM" : "Uso elevado de RAM";
        }
        if (comp.contains("leitura")) return "Leitura em disco elevada";
        if (comp.contains("escrita")) return "Gravação em disco elevada";
        if (comp.contains("disco") || comp.contains("armazenamento")) return "Espaço em disco elevado";
        if (comp.contains("download")) return "Alto tráfego de download";
        if (comp.contains("upload")) return "Alto tráfego de upload";
        if (comp.contains("latência") || comp.contains("latencia")) return "Pico de latência na rede";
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

    private static String[] classificarFarolServidor(int total, int criticos, int abertos,
                                                     int abertosCriticos, int qtdDowntime, double dispPct) {
        if (criticos >= 4 || abertosCriticos > 0 || qtdDowntime > 0 || dispPct < 99.0) {
            return new String[]{"vermelho", "Crítico"};
        }
        if (criticos >= 1 || total >= 4 || abertos > 0) {
            return new String[]{"amarelo", "Atenção"};
        }
        return new String[]{"verde", "Estável"};
    }

    private static String[] classificarFarolEmpresa(int srvCriticos, int srvAtencao, int quedasDowntime,
                                                    int abertosCriticos, int totalAlertas, double dispMediaPct) {
        if (srvCriticos > 0 || quedasDowntime > 0 || abertosCriticos > 0 || dispMediaPct < 99.0) {
            return new String[]{
                    "vermelho",
                    "Crítico",
                    "Os servidores da empresa registraram quedas ou situações críticas no mês, exigindo ação corretiva prioritária."
            };
        }
        if (srvAtencao > 0 || totalAlertas >= 5) {
            return new String[]{
                    "amarelo",
                    "Atenção",
                    "Os servidores mantiveram boa disponibilidade, mas apresentaram oscilações que merecem acompanhamento preventivo."
            };
        }
        String resumo = totalAlertas == 0
                ? "Excelente desempenho dos servidores: nenhum alerta ou queda registrada no mês."
                : "Servidores saudáveis ao longo do mês, com baixo volume de alertas e sem quedas.";
        return new String[]{"verde", "Estável", resumo};
    }

    private static List<ResumoRelatorio.SegmentoWaffle> distribuir100Quadrados(List<ItemWaffleInput> itens) {
        double total = 0.0;
        for (ItemWaffleInput item : itens) total += Math.max(0.0, item.valor);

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
                if (prox.fim.isAfter(atualFim)) atualFim = prox.fim;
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

    public static LocalDateTime parseDataAlerta(String texto) {
        if (texto == null || texto.isBlank()) return null;
        String limpo = texto.trim();
        try { return LocalDateTime.parse(limpo, FMT_ISO_ESPACO); } catch (Exception ignored) { }
        try { return LocalDateTime.parse(limpo, FMT_ISO_ESPACO_MIN); } catch (Exception ignored) { }
        try { return LocalDateTime.parse(limpo); } catch (Exception ignored) { }
        try { return OffsetDateTime.parse(limpo).toLocalDateTime(); } catch (Exception ignored) { }
        return null;
    }

    public static String formatarDuracao(double minutos) {
        long total = Math.max(0, Math.round(minutos));
        if (total < 1) return "< 1 min";
        if (total < 60) return total + " min";
        long horas = total / 60;
        long resto = total % 60;
        if (horas < 24) return resto > 0 ? horas + "h " + resto + "min" : horas + "h";
        long dias = horas / 24;
        long horasResto = horas % 24;
        return horasResto > 0 ? dias + "d " + horasResto + "h" : dias + "d";
    }

    private static double primeiroNumero(JsonNode node, String campo1, String campo2) {
        if (node == null || node.isMissingNode()) return 0.0;
        if (campo1 != null && node.has(campo1) && node.get(campo1).isNumber()) {
            return node.get(campo1).asDouble();
        }
        if (campo2 != null && node.has(campo2) && node.get(campo2).isNumber()) {
            return node.get(campo2).asDouble();
        }
        return 0.0;
    }

    private static double arredondar1(double v) { return Math.round(v * 10.0) / 10.0; }
    private static double arredondar2(double v) { return Math.round(v * 100.0) / 100.0; }
    private static String fmt1(double v) { return String.format(Locale.forLanguageTag("pt-BR"), "%.1f", v); }
    private static String fmt2(double v) { return String.format(Locale.forLanguageTag("pt-BR"), "%.2f", v); }

    private static String texto(JsonNode node, String campo) {
        if (node == null || !node.has(campo) || node.get(campo).isNull()) return "";
        return node.get(campo).asText("").trim();
    }
}
