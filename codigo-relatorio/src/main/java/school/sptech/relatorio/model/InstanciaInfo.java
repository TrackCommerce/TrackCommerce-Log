package school.sptech.relatorio.model;

/**
 * Representa uma instância monitorada vinculada a uma empresa (tabela instancia + empresa).
 */
public class InstanciaInfo {

    private final Integer idInstancia;
    private final String idEmpresa;
    private final String empresa;
    private final String nome;
    private final String descricao;
    private final String identificador;
    private final Double valorPorEstablished;

    public InstanciaInfo(Integer idInstancia, String idEmpresa, String empresa,
                         String nome, String descricao, String identificador) {
        this(idInstancia, idEmpresa, empresa, nome, descricao, identificador, null);
    }

    public InstanciaInfo(Integer idInstancia, String idEmpresa, String empresa,
                         String nome, String descricao, String identificador,
                         Double valorPorEstablished) {
        this.idInstancia = idInstancia;
        this.idEmpresa = idEmpresa;
        this.empresa = empresa;
        this.nome = nome;
        this.descricao = descricao == null ? "" : descricao;
        this.identificador = identificador;
        this.valorPorEstablished = valorPorEstablished;
    }

    public static String normalizarIdentificador(String valor) {
        if (valor == null) return "";
        return valor.trim().toLowerCase().replace("-", "").replace("_", "");
    }

    public Integer getIdInstancia() { return idInstancia; }
    public String getIdEmpresa() { return idEmpresa; }
    public String getEmpresa() { return empresa; }
    public String getNome() { return nome; }
    public String getDescricao() { return descricao; }
    public String getIdentificador() { return identificador; }
    public Double getValorPorEstablished() { return valorPorEstablished; }
    public String getIdentificadorCanonico() { return normalizarIdentificador(identificador); }
}
