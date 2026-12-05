package school.sptech.relatorio.model;

import java.util.List;

/**
 * Modelo consolidado com todas as métricas mensais de TODOS os servidores de uma empresa,
 * incluindo downtime (POSSIVEL_DOWNTIME), ranking Top 5 e impacto financeiro (base pricing.py em US$).
 */
public class ResumoRelatorio {

    public static class ComponenteStats {
        public String chave;
        public String nome;
        public String corHex;
        public String farolCor;
        public String farolStatus;
        public int total;
        public int criticos;
        public int avisos;
        public int abertos;
        public int reincidentes;
        public double maiorDuracaoMin;
        public String maiorDuracaoTexto;
    }

    public static class SegmentoWaffle {
        public String nome;
        public String corHex;
        public Integer quantidade; // nulo no waffle de tempo
        public double percentual;
        public int quadrados;
    }

    public static class ServidorResumo {
        public int posicaoRanking;
        public String nome;
        public String identificador;
        public String specsResumo;
        public String farolCor;
        public String farolStatus;
        public int totalAlertas;
        public int criticos;
        public int avisos;
        public int abertos;
        public int qtdDowntime;
        public double downtimeMin;
        public String downtimeTexto;
        public double disponibilidadePct;
        // Dados financeiros em US$ (base pricing.py)
        public double custoMensalUsd;
        public double custoInfraDowntimeUsd;
        public double prejuizoDowntimeUsd;
        public double impactoTotalUsd;
        public double avgEstablished;
        public Double valorPorEstablishedUsd;
        public String origemFinanceira;
    }

    public static class FinanceiroEmpresa {
        public boolean possuiDados;
        public int instanciasApuradas;
        public int diasPricingApurados;
        public double custoMensalFrotaUsd;
        public double custoInfraDowntimeUsd;
        public double prejuizoDowntimeUsd;
        public double impactoTotalUsd;
        public double pctImpactoSobreCustoMensal;
        public double avgEstablishedFrota;
        public String baseCalculoTexto;
    }

    public static class IncidenteResumo {
        public String servidor;
        public String dataInicio;
        public String duracaoTexto;
        public String componente;
        public String tipo;
        public String severidade;
        public String status;
        public String chaveJira;
        public boolean ehDowntime;
    }

    public static class PadraoPrevisibilidade {
        public String categoria;      // CPU | RAM/SWAP | REDE | DOWNTIME | DISCO | FINANCEIRO
        public String titulo;
        public String descricao;
        public String periodoCritico; // ex.: Noite (20h-22h) e Feriados
        public String severidade;     // verde | amarelo | vermelho
        public String instanciaAlvo;  // nome do servidor ou "Frota geral"
    }

    public static class PrevisaoDisco {
        public String servidor;
        public String identificador;
        public double usoAtualPct;
        public double taxaCrescimentoSemanalPct;
        public double limiteAlertaPct;
        public String dataPrevistaAlerta; // dd-MM-yyyy HH-mm-ss
        public String mensagem;
    }

    public static class PrevisaoFinanceiraProximoMes {
        public boolean possuiPrevisao;
        public double prejuizoTotalPrevistoUsd;
        public double acrescimoInstanciasUsd;
        public int qtdInstanciasImpactadas;
        public String instanciaPrincipal;
        public double custoDowntimePrevistoUsd;
        public int downtimesPrevistos;
        public String mensagem;
    }

    public static class PadroesInstancia {
        public String servidor;
        public String identificador;
        public String alertaMaisComum;
        public String periodoMaisComum;
        public int alertasNoite;
        public int alertasFds;
        public int alertasFeriados;
        public int downtimesPosRede;
        public double mediaEstablishedMadrugada;
        public double mediaEstablishedDia;
        public double reducaoEstablishedMadrugadaPct;
    }   

    // Identificação da empresa e competência
    public String idEmpresa;
    public String empresa;
    public String mesCodigo;      // YYYY-MM
    public String mesRotulo;      // ex.: Novembro/2026
    public String periodoInicio;  // DD/MM/YYYY
    public String periodoFim;     // DD/MM/YYYY
    public String emitidoEm;      // DD/MM/YYYY HH:mm

    // Frota
    public int totalServidores;
    public int servidoresEstaveis;
    public int servidoresAtencao;
    public int servidoresCriticos;

    // Farol geral da empresa
    public String farolCor;       // verde | amarelo | vermelho
    public String farolStatus;    // Estável | Atenção | Crítico
    public String farolResumo;

    // KPIs consolidados da empresa
    public double disponibilidadeMediaPct;
    public double downtimeTotalMin;
    public String downtimeTotalTexto;
    public int totalQuedasDowntime;
    public int servidoresComDowntime;

public int totalAlertas;
    public int criticos;
    public int avisos;
    public int abertos;
    public int resolvidos;
    public double taxaResolucaoPct;
    public double taxaReincidenciaPct;
    public String tempoMedioNormalizacaoTexto;
    public String tendenciaDirecao; // melhora | estavel | piora
    public String tendenciaTitulo;
    public String tendenciaTexto;

    // Detalhamentos
    public List<ComponenteStats> componentes;
    public List<SegmentoWaffle> waffleComponentes;
    public List<SegmentoWaffle> waffleTempo;
    public boolean semAlertas;

    public FinanceiroEmpresa financeiro;
    public List<ServidorResumo> top5Servidores;
    public double concentracaoTop5Pct;
    public List<ServidorResumo> servidoresFinanceiro;

    public List<String> destaques;
    public List<String> recomendacoes;
    public List<IncidenteResumo> incidentes;

    // Padrões mensais e previsibilidade
    public List<PadraoPrevisibilidade> padroesPrevisibilidade;
    public List<PrevisaoDisco> previsoesDisco;
    public PrevisaoFinanceiraProximoMes previsaoFinanceiraProximoMes;
    public List<PadroesInstancia> padroesPorInstancia;
}
