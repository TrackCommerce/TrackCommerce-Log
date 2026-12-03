package school.sptech.service;

import school.sptech.model.Fonte;

/**
 * Traduz o nome do componente cadastrado no banco (ex.: "CPU") para o lugar onde a métrica
 * está no JSON Gold (seção, campo e fator de conversão de unidade).
 *
 * Classe sem atributos de instância: só tem constante e método estático.
 * Foi escrita com if/else (em vez de switch/Map) para ficar simples de ler e de dar manutenção.
 */
public final class FonteResolver {

    // ==================================================================
    // ATRIBUTOS
    // ==================================================================

    /** Componentes que o ETL consegue entregar no Gold (os demais são ignorados com um aviso). */
    public static final String[] COMPONENTES_SUPORTADOS = {
            "CPU", "CPU - Load Average", "CPU - IOwait",
            "Memoria RAM", "Memoria Swap", "Swap - Paginacao",
            "Armazenamento", "Leitura de Disco", "Escrita de Disco",
            "Disco - Latencia", "Disco - IOPS",
            "Rede - Download", "Rede - Upload",
            "Rede - Ping Externo", "Rede - Conexoes ESTABLISHED",
            "Rede - Perda de Pacotes Local", "Rede - Perda de Pacotes Externa",
            "Rede - Pacotes Download", "Rede - Pacotes Upload"
    };

    // ==================================================================
    // CONSTRUTORES
    // ==================================================================

    /** Construtor privado: a classe não deve ser instanciada. */
    private FonteResolver() {
    }

    // ==================================================================
    // MÉTODOS
    // ==================================================================

    /** Devolve a Fonte do componente (usando unidade padrão), ou null se não for conhecido. */
    public static Fonte para(String componente) {
        return para(componente, null);
    }

    /** Devolve a Fonte do componente considerando a unidade cadastrada no banco, ou null se não for conhecido. */
    public static Fonte para(String componente, String unidade) {
        if (componente == null) {
            return null;
        }
        String un = unidade == null ? "" : unidade.trim().toLowerCase();

        // CPU
        if (componente.equals("CPU")) {
            return new Fonte("cpu", "cpu_percent", 1.0);
        }
        if (componente.equals("CPU - Load Average")) {
            return new Fonte("cpu", "load_1m", 1.0);
        }
        if (componente.equals("CPU - IOwait")) {
            return new Fonte("cpu", "cpu_iowait_pct", 1.0);
        }

        // Memória RAM e Swap
        if (componente.equals("Memoria RAM")) {
            return new Fonte("ram", "ram_percent", 1.0);
        }
        if (componente.equals("Memoria Swap")) {
            return new Fonte("swap", "swap_percent", 1.0);
        }
        if (componente.equals("Swap - Paginacao")) {
            return new Fonte("swap", "swap_sout_mb_s", 1.0);
        }

        // Disco / Armazenamento
        if (componente.equals("Armazenamento")) {
            return new Fonte("disco", "disco_percent", 1.0);
        }
        // O ETL grava bytes/s e MB/s; usando bytes/s com fator 1/1e6 mantém retrocompatibilidade com JSONs antigos.
        if (componente.equals("Leitura de Disco")) {
            return new Fonte("disco", "disco_leitura_bytes_s", 1.0 / 1000000.0);
        }
        if (componente.equals("Escrita de Disco")) {
            return new Fonte("disco", "disco_escrita_bytes_s", 1.0 / 1000000.0);
        }
        if (componente.equals("Disco - Latencia")) {
            return new Fonte("disco", "disco_latencia_ms", 1.0);
        }
        if (componente.equals("Disco - IOPS")) {
            return new Fonte("disco", "disco_iops_total", 1.0);
        }

        // Rede (Download/Upload aceitam tanto MB/m quanto o legado Mbps)
        if (componente.equals("Rede - Download")) {
            if (un.equals("mbps")) {
                return new Fonte("rede", "rede_download_bytes_s", 8.0 / 1000000.0);
            }
            return new Fonte("rede", "rede_download_mb_m", 1.0);
        }
        if (componente.equals("Rede - Upload")) {
            if (un.equals("mbps")) {
                return new Fonte("rede", "rede_upload_bytes_s", 8.0 / 1000000.0);
            }
            return new Fonte("rede", "rede_upload_mb_m", 1.0);
        }
        if (componente.equals("Rede - Ping Externo") || componente.equals("Latencia API Pagamento")) {
            return new Fonte("rede", "globalping_latencia_ms", 1.0);
        }
        if (componente.equals("Rede - Conexoes ESTABLISHED")) {
            return new Fonte("rede", "rede_established_pct", 1.0);
        }
        if (componente.equals("Rede - Perda de Pacotes Local")) {
            return new Fonte("rede", "rede_perda_pacotes_local", 1.0);
        }
        if (componente.equals("Rede - Perda de Pacotes Externa")) {
            return new Fonte("rede", "globalping_perda_pacotes", 1.0);
        }
        if (componente.equals("Rede - Pacotes Download")) {
            return new Fonte("rede", "rede_download_mil_pacotes_m", 1.0);
        }
        if (componente.equals("Rede - Pacotes Upload")) {
            return new Fonte("rede", "rede_upload_mil_pacotes_m", 1.0);
        }

        System.err.println("[AVISO] Componente sem mapeamento: " + componente);
        return null;
    }
}
