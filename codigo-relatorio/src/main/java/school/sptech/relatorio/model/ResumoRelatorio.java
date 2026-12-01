package school.sptech.relatorio.model;

import java.util.List;

/**
 * Modelo consolidado com todas as métricas mensais usadas para renderizar o HTML/PDF.
 */
public class ResumoRelatorio {

    public static class FichaTecnica {
        public String os;
        public Integer vcpus;
        public Double ramTotalGb;
        public Double discoTotalGb;
        public Double usoAtualCpu;
        public Double usoAtualRam;
        public Double usoAtualDisco;
    }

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

    public static class FinanceiroMensal {
        public int diasApurados;
        public Double custoMensalEstimado;
        public double impactoTotalDowntime;
        public double downtimeMinutos;
    }

    public static class IncidenteResumo {
        public String dataInicio;
        public String duracaoTexto;
        public String componente;
        public String tipo;
        public String severidade;
        public String status;
        public String chaveJira;
    }

    public InstanciaInfo instancia;
    public String mesCodigo;      // YYYY-MM
    public String mesRotulo;      // ex.: Novembro/2026
    public String periodoInicio;  // DD/MM/YYYY
    public String periodoFim;     // DD/MM/YYYY
    public String emitidoEm;      // DD/MM/YYYY HH:mm

    public FichaTecnica fichaTecnica;
    public String farolCor;       // verde | amarelo | vermelho
    public String farolStatus;    // Estável | Atenção | Crítico
    public String farolResumo;

    public double estabilidadePct;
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

    public List<ComponenteStats> componentes;
    public List<SegmentoWaffle> waffleComponentes;
    public List<SegmentoWaffle> waffleTempo;
    public boolean semAlertas;
    public FinanceiroMensal financeiro;
    public List<String> destaques;
    public List<String> recomendacoes;
    public List<IncidenteResumo> incidentes;
}
