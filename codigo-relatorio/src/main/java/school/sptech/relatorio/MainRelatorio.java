package school.sptech.relatorio.service;

import com.fasterxml.jackson.databind.JsonNode;
import school.sptech.relatorio.model.InstanciaInfo;
import school.sptech.relatorio.model.ResumoRelatorio;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Consolida todas as métricas do mês fechado para TODOS os servidores de uma empresa:
 * - Farol geral da frota + distribuição de servidores + 5 mini-faróis (CPU, RAM, Disco, Rede, Downtime)
 * - Downtime acumulado via POSSIVEL_DOWNTIME (alertas.json) sem contaminar CPU
 * - Ranking Top 5 instâncias com mais alertas totalizados
 * - Relação Downtime x Perdas Financeiras em US$ alinhada às fórmulas de TrackCommerce-Captura/pricing.py
 * - 2 Waffles 10x10 (100 quadrados exatos via Método dos Maiores Restos)
 * - Análise de padrões mensais e previsibilidade (CPU noite/feriados, ESTABLISHED madrugada,
 *   RAM/Swap em feriados, correlação Rede -> Downtime, projeção de Disco e prejuízo do próximo mês)
 * - Síntese executiva (Gestor) + Anexo operacional de incidentes
 */
public class CalculadoraMetricasService {

    private static final DateTimeFormatter FMT_DATA_BR = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter FMT_DATA_HORA_BR = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final DateTimeFormatter FMT_DATA_HORA_SEG_BR = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");
    private static final DateTimeFormatter FMT_PREVISAO_DISCO = DateTimeFormatter.ofPattern("dd-MM-yyyy HH-mm-ss");
    private static final DateTimeFormatter FMT_ISO_ESPACO = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter FMT_ISO_ESPACO_MIN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    // Constantes paramétricas idênticas ao TrackCommerce-Captura/pricing.py
    private static final double HOURS_PER_MONTH = 730.0;
    private static final double FALLBACK_PER_VCPU_HOUR = 0.02;
    private static final double FALLBACK_PER_GB_RAM_HOUR = 0.005;
    private static final double FALLBACK_PER_GB_DISK_MONTH = 0.01;
    private static final double LIMITE_ALERTA_DISCO_PCT = 85.0;

    private static final String[] MESES_PT = {
            "Janeiro", "Fevereiro", "Março", "Abril", "Maio", "Junho",
            "Julho", "Agosto", "Setembro", "Outubro", "Novembro", "Dezembro"
    };

    private static final Set<String> FERIADOS_FIXOS = Set.of(
            "01-01", // Ano Novo
            "03-15", // Dia do Consumidor
            "04-21", // Tiradentes
            "05-01", // Dia do Trabalho
            "06-12", // Dia dos Namorados
            "09-07", // Independência
            "10-12", // Dia das Crianças
            "11-02", // Finados
            "11-11", // 11.11
            "11-15", // Proclamação da República
            "11-20", // Consciência Negra
            "12-12", // 12.12
            "12-25"  // Natal
    );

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

    private static class PontoMetrica {
        final LocalDateTime timestamp;
        final double valor;

        PontoMetrica(LocalDateTime timestamp, double valor) {
            this.timestamp = timestamp;
            this.valor = valor;
        }
    }

    private static class MetricasHistoricoInstancia {
        double somaEstMadrugada;
        int qtdEstMadrugada;
        double somaEstDia;
        int qtdEstDia;

        double somaRamFeriado;
        int qtdRamFeriado;
        double somaRamNormal;
        int qtdRamNormal;

        double somaSwapFeriado;
        int qtdSwapFeriado;
        double somaSwapNormal;
        int qtdSwapNormal;

        List<PontoMetrica> pontosDisco = new ArrayList<>();
    }

    /** Overload retrocompatível (sem históricos diários). */
    public ResumoRelatorio calcularEmpresaMesFechado(String idEmpresa,
                                                     String nomeEmpresa,
                                                     List<InstanciaInfo> instancias,
                                                     YearMonth mes,
                                                     JsonNode alertasJson,
                                                     Map<String, JsonNode> atualPorIdCanonico,
                                                     JsonNode pricingJson,
                                                     LocalDateTime emitidoEm) {
        return calcularEmpresaMesFechado(
                idEmpresa, nomeEmpresa, instancias, mes,
                alertasJson, atualPorIdCanonico, Collections.emptyMap(), pricingJson, emitidoEm);
    }

    public ResumoRelatorio calcularEmpresaMesFechado(String idEmpresa,
                                                     String nomeEmpresa,
                                                     List<InstanciaInfo> instancias,
                                                     YearMonth mes,
                                                     JsonNode alertasJson,
                                                     Map<String, JsonNode> atualPorIdCanonico,
                                                     Map<String, Map<String, JsonNode>> historicosPorIdCanonico,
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

        // Acumuladores globais para padrões e previsibilidade
        int cpuNoiteGlobal = 0;
        int cpuFeriadoGlobal = 0;
        int cpuTotalGlobal = 0;
        int ramFeriadoAlertasGlobal = 0;
        int ramTotalAlertasGlobal = 0;
        int alertasNoiteGlobal = 0;
        int alertasFdsGlobal = 0;
        int downtimesPosRedeGlobal = 0;

        double somaEstMadrugadaGlobal = 0.0;
        int qtdEstMadrugadaGlobal = 0;
        double somaEstDiaGlobal = 0.0;
        int qtdEstDiaGlobal = 0;

        double somaRamFeriadoGlobal = 0.0;
        int qtdRamFeriadoGlobal = 0;
        double somaRamNormalGlobal = 0.0;
        int qtdRamNormalGlobal = 0;

        double somaSwapFeriadoGlobal = 0.0;
        int qtdSwapFeriadoGlobal = 0;
        double somaSwapNormalGlobal = 0.0;
        int qtdSwapNormalGlobal = 0;

        List<ResumoRelatorio.PrevisaoDisco> previsoesDisco = new ArrayList<>();
        List<ResumoRelatorio.PadroesInstancia> padroesPorInstancia = new ArrayList<>();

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
            Map<String, JsonNode> historicosMes = historicosPorIdCanonico != null
                    ? historicosPorIdCanonico.get(idNorm)
                    : null;
            PricingMesInstancia pricingInst = extrairPricingInstanciaMes(pricingJson, idNorm, mes);

            List<Intervalo> intervalosTodos = new ArrayList<>();
            List<Intervalo> intervalosCriticos = new ArrayList<>();
            List<Intervalo> intervalosDowntime = new ArrayList<>();
            List<Intervalo> intervalosRede = new ArrayList<>();

            Map<String, Integer> contagemCompSrv = new HashMap<>();
            Map<String, Integer> contagemPeriodoSrv = new HashMap<>();
            int srvAlertasNoite = 0;
            int srvAlertasFds = 0;
            int srvAlertasFeriados = 0;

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

                    // Classificação temporal para padrões mensais
                    String faixaHoraria = classificarFaixaHoraria(dtInicio.getHour());
                    boolean ehNoite = dtInicio.getHour() >= 18;
                    boolean ehFds = ehFimDeSemana(dtInicio.toLocalDate());
                    boolean ehFeriado = ehFeriadoOuPicoEcommerce(dtInicio.toLocalDate());

                    contagemCompSrv.merge(categoria, 1, Integer::sum);
                    contagemPeriodoSrv.merge(faixaHoraria, 1, Integer::sum);
                    if (ehNoite) {
                        srvAlertasNoite++;
                        alertasNoiteGlobal++;
                    }
                    if (ehFds) {
                        srvAlertasFds++;
                        alertasFdsGlobal++;
                    }
                    if (ehFeriado) {
                        srvAlertasFeriados++;
                    }

                    if ("cpu".equals(categoria)) {
                        cpuTotalGlobal++;
                        if (ehNoite) cpuNoiteGlobal++;
                        if (ehFeriado) cpuFeriadoGlobal++;
                    } else if ("ram".equals(categoria)) {
                        ramTotalAlertasGlobal++;
                        if (ehFeriado) ramFeriadoAlertasGlobal++;
                    } else if ("rede".equals(categoria)) {
                        intervalosRede.add(new Intervalo(inicioRecorte, fimRecorte));
                    }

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

            // Correlação Rede -> Downtime nesta instância (alerta de rede nos 30 min anteriores à queda)
            int srvDowntimesPosRede = contarDowntimesPrecedidosPorRede(intervalosDowntime, intervalosRede);
            downtimesPosRedeGlobal += srvDowntimesPosRede;

            // Análise dos históricos diários (ESTABLISHED madrugada, RAM/Swap feriados, projeção de Disco)
            MetricasHistoricoInstancia histMet = analisarHistoricosMesInstancia(historicosMes);
            somaEstMadrugadaGlobal += histMet.somaEstMadrugada;
            qtdEstMadrugadaGlobal += histMet.qtdEstMadrugada;
            somaEstDiaGlobal += histMet.somaEstDia;
            qtdEstDiaGlobal += histMet.qtdEstDia;
            somaRamFeriadoGlobal += histMet.somaRamFeriado;
            qtdRamFeriadoGlobal += histMet.qtdRamFeriado;
            somaRamNormalGlobal += histMet.somaRamNormal;
            qtdRamNormalGlobal += histMet.qtdRamNormal;
            somaSwapFeriadoGlobal += histMet.somaSwapFeriado;
            qtdSwapFeriadoGlobal += histMet.qtdSwapFeriado;
            somaSwapNormalGlobal += histMet.somaSwapNormal;
            qtdSwapNormalGlobal += histMet.qtdSwapNormal;

            ResumoRelatorio.PrevisaoDisco prevDisco = calcularPrevisaoDisco(inst, histMet.pontosDisco);
            if (prevDisco != null) {
                previsoesDisco.add(prevDisco);
            }

            ResumoRelatorio.PadroesInstancia pi = new ResumoRelatorio.PadroesInstancia();
            pi.servidor = inst.getNome();
            pi.identificador = inst.getIdentificador();
            pi.alertaMaisComum = nomeCategoriaMaisComum(contagemCompSrv);
            pi.periodoMaisComum = chaveMaisComum(contagemPeriodoSrv, "Sem ocorrências");
            pi.alertasNoite = srvAlertasNoite;
            pi.alertasFds = srvAlertasFds;
            pi.alertasFeriados = srvAlertasFeriados;
            pi.downtimesPosRede = srvDowntimesPosRede;
            pi.mediaEstablishedMadrugada = histMet.qtdEstMadrugada > 0
                    ? arredondar1(histMet.somaEstMadrugada / histMet.qtdEstMadrugada) : 0.0;
            pi.mediaEstablishedDia = histMet.qtdEstDia > 0
                    ? arredondar1(histMet.somaEstDia / histMet.qtdEstDia) : 0.0;
            pi.reducaoEstablishedMadrugadaPct = (pi.mediaEstablishedDia > 0 && histMet.qtdEstMadrugada > 0)
                    ? arredondar1(Math.max(0.0, ((pi.mediaEstablishedDia - pi.mediaEstablishedMadrugada) / pi.mediaEstablishedDia) * 100.0))
                    : 0.0;
            padroesPorInstancia.add(pi);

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

        // Previsão financeira do próximo mês + consolidação dos padrões de previsibilidade
        ResumoRelatorio.PrevisaoFinanceiraProximoMes prevFin = calcularPrevisaoFinanceiraProximoMes(
                resumosServidores, fin, totalQuedasDowntimeGlobal, tendenciaDirecao);

        List<ResumoRelatorio.PadraoPrevisibilidade> padroesPrevisibilidade = montarPadroesPrevisibilidade(
                cpuTotalGlobal, cpuNoiteGlobal, cpuFeriadoGlobal,
                alertasNoiteGlobal, alertasFdsGlobal, totalAlertas,
                somaEstMadrugadaGlobal, qtdEstMadrugadaGlobal, somaEstDiaGlobal, qtdEstDiaGlobal,
                somaRamFeriadoGlobal, qtdRamFeriadoGlobal, somaRamNormalGlobal, qtdRamNormalGlobal,
                somaSwapFeriadoGlobal, qtdSwapFeriadoGlobal, somaSwapNormalGlobal, qtdSwapNormalGlobal,
                ramFeriadoAlertasGlobal, ramTotalAlertasGlobal,
                downtimesPosRedeGlobal, totalQuedasDowntimeGlobal,
                previsoesDisco, prevFin);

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

        r.padroesPrevisibilidade = padroesPrevisibilidade;
        r.previsoesDisco = previsoesDisco;
        r.previsaoFinanceiraProximoMes = prevFin;
        r.padroesPorInstancia = padroesPorInstancia;

        List<ResumoRelatorio.IncidenteResumo> incidentesLimitados = new ArrayList<>();
        int limInc = Math.min(40, todosIncidentes.size());
        for (int i = 0; i < limInc; i++) {
            incidentesLimitados.add(todosIncidentes.get(i).resumo);
        }
        r.incidentes = incidentesLimitados;
        return r;
    }

    // ======================================================================================
    // ANÁLISE DE PADRÕES MENSAIS E PREVISIBILIDADE
    // ======================================================================================

    private MetricasHistoricoInstancia analisarHistoricosMesInstancia(Map<String, JsonNode> historicosMes) {
        MetricasHistoricoInstancia acc = new MetricasHistoricoInstancia();
        if (historicosMes == null || historicosMes.isEmpty()) {
            return acc;
        }

        for (JsonNode doc : historicosMes.values()) {
            if (doc == null) continue;

            // 1. Rede -> ESTABLISHED na madrugada (00h-05h59) vs. restante do dia
            JsonNode redeHist = doc.path("rede").path("historico");
            if (redeHist.isArray()) {
                for (JsonNode item : redeHist) {
                    LocalDateTime ts = parseDataAlerta(texto(item, "timestamp"));
                    if (ts == null) continue;
                    double est = primeiroNumero(item, "rede_established", "established");
                    if (est <= 0) continue;
                    if (ts.getHour() < 6) {
                        acc.somaEstMadrugada += est;
                        acc.qtdEstMadrugada++;
                    } else {
                        acc.somaEstDia += est;
                        acc.qtdEstDia++;
                    }
                }
            }

            // 2. RAM e Swap em feriados vs. dias normais
            JsonNode ramHist = doc.path("ram").path("historico");
            if (ramHist.isArray()) {
                for (JsonNode item : ramHist) {
                    LocalDateTime ts = parseDataAlerta(texto(item, "timestamp"));
                    if (ts == null) continue;
                    boolean feriado = ehFeriadoOuPicoEcommerce(ts.toLocalDate());
                    double ramPct = primeiroNumero(item, "ram_percent", "uso_pct");
                    double swapPct = primeiroNumero(item, "swap_percent", "swap_uso_pct");
                    if (ramPct > 0) {
                        if (feriado) {
                            acc.somaRamFeriado += ramPct;
                            acc.qtdRamFeriado++;
                        } else {
                            acc.somaRamNormal += ramPct;
                            acc.qtdRamNormal++;
                        }
                    }
                    if (swapPct >= 0 && (item.has("swap_percent") || item.has("swap_uso_pct"))) {
                        if (feriado) {
                            acc.somaSwapFeriado += swapPct;
                            acc.qtdSwapFeriado++;
                        } else {
                            acc.somaSwapNormal += swapPct;
                            acc.qtdSwapNormal++;
                        }
                    }
                }
            }

            // 3. Disco -> série temporal para taxa de crescimento semanal
            JsonNode discoHist = doc.path("disco").path("historico");
            if (discoHist.isArray()) {
                for (JsonNode item : discoHist) {
                    LocalDateTime ts = parseDataAlerta(texto(item, "timestamp"));
                    if (ts == null) continue;
                    double discoPct = primeiroNumero(item, "disco_percent", "disk_root_percent");
                    if (discoPct <= 0) {
                        discoPct = primeiroNumero(item, "uso_pct", "percent");
                    }
                    if (discoPct > 0) {
                        acc.pontosDisco.add(new PontoMetrica(ts, discoPct));
                    }
                }
            }
        }
        return acc;
    }

    private ResumoRelatorio.PrevisaoDisco calcularPrevisaoDisco(InstanciaInfo inst, List<PontoMetrica> pontos) {
        if (pontos == null || pontos.size() < 2) {
            return null;
        }
        pontos.sort(Comparator.comparing(p -> p.timestamp));
        PontoMetrica primeiro = pontos.get(0);
        PontoMetrica ultimo = pontos.get(pontos.size() - 1);

        double horasDecorridas = Duration.between(primeiro.timestamp, ultimo.timestamp).toSeconds() / 3600.0;
        if (horasDecorridas < 24.0) {
            return null;
        }

        double deltaPct = ultimo.valor - primeiro.valor;
        double taxaPorSemana = (deltaPct / horasDecorridas) * 168.0; // 7 dias = 168h
        if (taxaPorSemana <= 0.1 || ultimo.valor >= LIMITE_ALERTA_DISCO_PCT) {
            return null;
        }

        double faltantePct = LIMITE_ALERTA_DISCO_PCT - ultimo.valor;
        double horasAteLimite = (faltantePct / taxaPorSemana) * 168.0;
        // Limita projeção a 365 dias para evitar datas irreais
        if (horasAteLimite > 24.0 * 365.0) {
            return null;
        }

        LocalDateTime dataPrevista = ultimo.timestamp.plusSeconds(Math.round(horasAteLimite * 3600.0));
        ResumoRelatorio.PrevisaoDisco prev = new ResumoRelatorio.PrevisaoDisco();
        prev.servidor = inst.getNome();
        prev.identificador = inst.getIdentificador();
        prev.usoAtualPct = arredondar1(ultimo.valor);
        prev.taxaCrescimentoSemanalPct = arredondar2(taxaPorSemana);
        prev.limiteAlertaPct = LIMITE_ALERTA_DISCO_PCT;
        prev.dataPrevistaAlerta = dataPrevista.format(FMT_PREVISAO_DISCO);
        prev.mensagem = "Possível alerta de DISCO em " + prev.dataPrevistaAlerta
                + " na instância " + inst.getNome()
                + " caso mantenha aumento de " + fmt1(prev.taxaCrescimentoSemanalPct)
                + "% ao longo da semana (uso atual: " + fmt1(prev.usoAtualPct) + "%).";
        return prev;
    }

    private ResumoRelatorio.PrevisaoFinanceiraProximoMes calcularPrevisaoFinanceiraProximoMes(
            List<ResumoRelatorio.ServidorResumo> servidores,
            ResumoRelatorio.FinanceiroEmpresa fin,
            int totalQuedasDowntime,
            String tendenciaDirecao) {
        ResumoRelatorio.PrevisaoFinanceiraProximoMes prev = new ResumoRelatorio.PrevisaoFinanceiraProximoMes();
        if (servidores == null || servidores.isEmpty()) {
            prev.possuiPrevisao = false;
            return prev;
        }

        double fatorTendencia = "piora".equals(tendenciaDirecao) ? 1.15
                : ("melhora".equals(tendenciaDirecao) ? 0.90 : 1.0);

        double acrescimoInstancias = 0.0;
        int qtdImpactadas = 0;
        String principal = null;
        double maiorCustoImpactado = -1.0;

        for (ResumoRelatorio.ServidorResumo s : servidores) {
            if ("vermelho".equals(s.farolCor) || "amarelo".equals(s.farolCor)) {
                double fatorUpgrade = "vermelho".equals(s.farolCor) ? 0.25 : 0.12;
                double delta = s.custoMensalUsd * fatorUpgrade;
                if (delta > 0) {
                    acrescimoInstancias += delta;
                    qtdImpactadas++;
                    if (delta > maiorCustoImpactado) {
                        maiorCustoImpactado = delta;
                        principal = s.nome;
                    }
                }
            }
        }

        double custoDowntimePrevisto = (fin != null ? fin.impactoTotalUsd : 0.0) * fatorTendencia;
        int downtimesPrevistos = (int) Math.round(totalQuedasDowntime * fatorTendencia);
        double totalPrevisto = acrescimoInstancias + custoDowntimePrevisto;

        prev.possuiPrevisao = totalPrevisto > 0.0;
        prev.acrescimoInstanciasUsd = arredondar2(acrescimoInstancias);
        prev.qtdInstanciasImpactadas = qtdImpactadas;
        prev.instanciaPrincipal = principal != null ? principal : servidores.get(0).nome;
        prev.custoDowntimePrevistoUsd = arredondar2(custoDowntimePrevisto);
        prev.downtimesPrevistos = downtimesPrevistos;
        prev.prejuizoTotalPrevistoUsd = arredondar2(totalPrevisto);

        if (prev.possuiPrevisao) {
            prev.mensagem = "Possível prejuízo de US$ " + fmt2(prev.prejuizoTotalPrevistoUsd)
                    + " no próximo mês: +US$ " + fmt2(prev.acrescimoInstanciasUsd)
                    + " no custo estimado de " + Math.max(1, prev.qtdInstanciasImpactadas)
                    + " instância(s) (destaque: " + prev.instanciaPrincipal + ")"
                    + " e +US$ " + fmt2(prev.custoDowntimePrevistoUsd)
                    + " por downtimes previstos ao longo do mês (" + prev.downtimesPrevistos + " queda(s) estimada(s)).";
        }
        return prev;
    }

    private List<ResumoRelatorio.PadraoPrevisibilidade> montarPadroesPrevisibilidade(
            int cpuTotal, int cpuNoite, int cpuFeriado,
            int alertasNoite, int alertasFds, int totalAlertas,
            double somaEstMadrugada, int qtdEstMadrugada, double somaEstDia, int qtdEstDia,
            double somaRamFeriado, int qtdRamFeriado, double somaRamNormal, int qtdRamNormal,
            double somaSwapFeriado, int qtdSwapFeriado, double somaSwapNormal, int qtdSwapNormal,
            int ramFeriadoAlertas, int ramTotalAlertas,
            int downtimesPosRede, int totalQuedasDowntime,
            List<ResumoRelatorio.PrevisaoDisco> previsoesDisco,
            ResumoRelatorio.PrevisaoFinanceiraProximoMes prevFin) {
        List<ResumoRelatorio.PadraoPrevisibilidade> lista = new ArrayList<>();

        // 1. CPU à noite e feriados
        if (cpuTotal > 0 && (cpuNoite > 0 || cpuFeriado > 0)) {
            double pctNoite = arredondar1((cpuNoite * 100.0) / cpuTotal);
            ResumoRelatorio.PadraoPrevisibilidade p = new ResumoRelatorio.PadraoPrevisibilidade();
            p.categoria = "CPU";
            p.titulo = "Aumento de CPU no período da noite e em feriados";
            p.periodoCritico = "Noite (20h–22h) e Feriados";
            p.instanciaAlvo = "Frota geral";
            p.severidade = pctNoite >= 50.0 ? "vermelho" : "amarelo";
            p.descricao = fmt1(pctNoite) + "% dos alertas de CPU ocorreram no período noturno ("
                    + cpuNoite + " de " + cpuTotal + "), com " + cpuFeriado
                    + " ocorrência(s) em feriados/datas comerciais.";
            lista.add(p);
        }

        // 2. Concentração noturna e finais de semana (visão geral)
        if (totalAlertas > 0 && (alertasNoite > 0 || alertasFds > 0)) {
            double pctNoite = arredondar1((alertasNoite * 100.0) / totalAlertas);
            double pctFds = arredondar1((alertasFds * 100.0) / totalAlertas);
            ResumoRelatorio.PadraoPrevisibilidade p = new ResumoRelatorio.PadraoPrevisibilidade();
            p.categoria = "SAZONALIDADE";
            p.titulo = "Concentração de alertas à noite e nos finais de semana";
            p.periodoCritico = "20h–22h e Sáb/Dom";
            p.instanciaAlvo = "Frota geral";
            p.severidade = (pctNoite >= 45.0 || pctFds >= 35.0) ? "amarelo" : "verde";
            p.descricao = fmt1(pctNoite) + "% dos alertas do mês ocorreram no período noturno e "
                    + fmt1(pctFds) + "% em finais de semana, refletindo o comportamento de pico do e-commerce.";
            lista.add(p);
        }

        // 3. Diminuição de ESTABLISHED na madrugada
        if (qtdEstMadrugada > 0 && qtdEstDia > 0) {
            double mediaMad = somaEstMadrugada / qtdEstMadrugada;
            double mediaDia = somaEstDia / qtdEstDia;
            if (mediaDia > 0 && mediaMad < mediaDia) {
                double quedaPct = arredondar1(((mediaDia - mediaMad) / mediaDia) * 100.0);
                ResumoRelatorio.PadraoPrevisibilidade p = new ResumoRelatorio.PadraoPrevisibilidade();
                p.categoria = "REDE";
                p.titulo = "Diminuição de requisições ESTABLISHED na madrugada";
                p.periodoCritico = "Madrugada (00h–06h)";
                p.instanciaAlvo = "Frota geral";
                p.severidade = "verde";
                p.descricao = "Queda média de " + fmt1(quedaPct) + "% nas conexões ESTABLISHED na madrugada ("
                        + fmt1(mediaMad) + " conexões vs. " + fmt1(mediaDia)
                        + " no restante do dia) — janela ideal para rotinas de manutenção e backups.";
                lista.add(p);
            }
        }

        // 4. Maior uso de RAM e SWAP em dias de feriados
        if ((qtdRamFeriado > 0 && qtdRamNormal > 0) || ramFeriadoAlertas > 0) {
            double ramFer = qtdRamFeriado > 0 ? arredondar1(somaRamFeriado / qtdRamFeriado) : 0.0;
            double ramNorm = qtdRamNormal > 0 ? arredondar1(somaRamNormal / qtdRamNormal) : 0.0;
            double swapFer = qtdSwapFeriado > 0 ? arredondar1(somaSwapFeriado / qtdSwapFeriado) : 0.0;
            double swapNorm = qtdSwapNormal > 0 ? arredondar1(somaSwapNormal / qtdSwapNormal) : 0.0;

            if (ramFer > ramNorm || swapFer > swapNorm || ramFeriadoAlertas > 0) {
                ResumoRelatorio.PadraoPrevisibilidade p = new ResumoRelatorio.PadraoPrevisibilidade();
                p.categoria = "RAM/SWAP";
                p.titulo = "Maior uso de RAM e SWAP em dias de feriados";
                p.periodoCritico = "Feriados e Datas Comerciais";
                p.instanciaAlvo = "Frota geral";
                p.severidade = (ramFer >= 75.0 || swapFer >= 25.0) ? "vermelho" : "amarelo";
                if (qtdRamFeriado > 0 && qtdRamNormal > 0) {
                    p.descricao = "Em feriados, a RAM média subiu para " + fmt1(ramFer) + "% (vs. " + fmt1(ramNorm)
                            + "% em dias normais) e o SWAP atingiu " + fmt1(swapFer) + "% (vs. " + fmt1(swapNorm) + "%).";
                } else {
                    p.descricao = ramFeriadoAlertas + " de " + ramTotalAlertas
                            + " alerta(s) de RAM/SWAP ocorreram em feriados e datas comerciais.";
                }
                lista.add(p);
            }
        }

        // 5. Downtimes comuns após maior uso de REDE
        if (totalQuedasDowntime > 0 && downtimesPosRede > 0) {
            double pctCorrelacao = arredondar1((downtimesPosRede * 100.0) / totalQuedasDowntime);
            ResumoRelatorio.PadraoPrevisibilidade p = new ResumoRelatorio.PadraoPrevisibilidade();
            p.categoria = "DOWNTIME";
            p.titulo = "Downtimes comuns após maior uso de REDE";
            p.periodoCritico = "Pós-pico de tráfego";
            p.instanciaAlvo = "Frota geral";
            p.severidade = "vermelho";
            p.descricao = downtimesPosRede + " de " + totalQuedasDowntime + " queda(s) ("
                    + fmt1(pctCorrelacao) + "%) foram precedidas por alertas de REDE nos 30 minutos anteriores.";
            lista.add(p);
        }

        // 6. Projeções de alerta de DISCO
        if (previsoesDisco != null) {
            for (ResumoRelatorio.PrevisaoDisco pd : previsoesDisco) {
                ResumoRelatorio.PadraoPrevisibilidade p = new ResumoRelatorio.PadraoPrevisibilidade();
                p.categoria = "DISCO";
                p.titulo = "Possível alerta de DISCO em " + pd.dataPrevistaAlerta;
                p.periodoCritico = "Tendência semanal (+" + fmt1(pd.taxaCrescimentoSemanalPct) + "%/sem)";
                p.instanciaAlvo = pd.servidor;
                p.severidade = pd.usoAtualPct >= 75.0 ? "vermelho" : "amarelo";
                p.descricao = pd.mensagem;
                lista.add(p);
            }
        }

        // 7. Projeção de prejuízo financeiro no próximo mês
        if (prevFin != null && prevFin.possuiPrevisao) {
            ResumoRelatorio.PadraoPrevisibilidade p = new ResumoRelatorio.PadraoPrevisibilidade();
            p.categoria = "FINANCEIRO";
            p.titulo = "Previsão de prejuízo de US$ " + fmt2(prevFin.prejuizoTotalPrevistoUsd) + " no próximo mês";
            p.periodoCritico = "Próximo mês";
            p.instanciaAlvo = prevFin.instanciaPrincipal;
            p.severidade = "vermelho";
            p.descricao = prevFin.mensagem;
            lista.add(p);
        }

        return lista;
    }

    private static int contarDowntimesPrecedidosPorRede(List<Intervalo> downtimes, List<Intervalo> alertasRede) {
        if (downtimes.isEmpty() || alertasRede.isEmpty()) return 0;
        int count = 0;
        for (Intervalo dt : downtimes) {
            LocalDateTime janelaAntes = dt.inicio.minusMinutes(30);
            boolean teveRedeAntes = false;
            for (Intervalo r : alertasRede) {
                if (!r.fim.isBefore(janelaAntes) && !r.inicio.isAfter(dt.inicio)) {
                    teveRedeAntes = true;
                    break;
                }
            }
            if (teveRedeAntes) count++;
        }
        return count;
    }

    private static String classificarFaixaHoraria(int hora) {
        if (hora < 6) return "Madrugada (00h–06h)";
        if (hora < 12) return "Manhã (06h–12h)";
        if (hora < 18) return "Tarde (12h–18h)";
        return "Noite (18h–24h)";
    }

    private static boolean ehFimDeSemana(LocalDate data) {
        DayOfWeek dow = data.getDayOfWeek();
        return dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY;
    }

    private static boolean ehFeriadoOuPicoEcommerce(LocalDate data) {
        String mmdd = String.format("%02d-%02d", data.getMonthValue(), data.getDayOfMonth());
        if (FERIADOS_FIXOS.contains(mmdd)) return true;
        if (data.getMonthValue() == 5 && data.getDayOfWeek() == DayOfWeek.SUNDAY && data.getDayOfMonth() >= 8 && data.getDayOfMonth() <= 14) {
            return true;
        }
        if (data.getMonthValue() == 8 && data.getDayOfWeek() == DayOfWeek.SUNDAY && data.getDayOfMonth() >= 8 && data.getDayOfMonth() <= 14) {
            return true;
        }
        if (data.getMonthValue() == 11 && data.getDayOfMonth() >= 22 && data.getDayOfMonth() <= 30) {
            DayOfWeek d = data.getDayOfWeek();
            return d == DayOfWeek.FRIDAY || d == DayOfWeek.SATURDAY || d == DayOfWeek.SUNDAY || d == DayOfWeek.MONDAY;
        }
        return false;
    }

    private static String nomeCategoriaMaisComum(Map<String, Integer> mapa) {
        String chave = chaveMaisComum(mapa, null);
        if (chave == null) return "Nenhum";
        for (String[] cat : CATEGORIAS) {
            if (cat[0].equals(chave)) return cat[1];
        }
        return chave.toUpperCase(Locale.ROOT);
    }

    private static String chaveMaisComum(Map<String, Integer> mapa, String padrao) {
        return mapa.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse(padrao);
    }

    /**
     * Aplica o modelo financeiro oficial de TrackCommerce-Captura/pricing.py (em US$):
     * - custo_mensal = monthly_cost (pricing_history) ou estimativa paramétrica (vCPU/RAM/Disco)
     * - custo_infra_downtime = (hourly_cost / 60) * downtime_min
     * - prejuizo_downtime = downtime_min * valor_por_established * qtd_media_established
     * - impacto_total = prejuizo_downtime + custo_infra_downtime (quando ambos aplicáveis)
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