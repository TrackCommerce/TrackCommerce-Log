package school.sptech.service;

// Jackson (jackson-databind): ObjectMapper lê/grava o alertas.json; DeserializationFeature permite ignorar chaves desconhecidas; JsonNode é a árvore do JSON Gold.
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

// java.io / java.nio.file: IOException (erro de leitura/gravação); Files/Path/StandardCopyOption manipulam o arquivo em disco.
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

// java.time: LocalDateTime = data e hora; ZoneId/ZonedDateTime fixam o fuso de Brasília; Duration calcula minutos sem atualização; DateTimeFormatter define o formato do texto; DateTimeParseException é lançada quando o texto não está nesse formato.
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

// java.util: coleções em memória (LinkedHashMap mantém a ordem de inserção).
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// Projeto: DTOs do alertas.json e modelos de domínio.
import school.sptech.dto.AlertaItemDto;
import school.sptech.dto.MaquinaDto;
import school.sptech.dto.RaizDto;
import school.sptech.model.Evento;
import school.sptech.model.Fonte;
import school.sptech.model.Intervalo;
import school.sptech.model.Nivel;
import school.sptech.model.Ponto;
import school.sptech.model.Regra;
import school.sptech.model.Resultado;

/**
 * Gera e mantém o alertas.json a partir do Gold do ETL e dos limites das regras.
 *
 * Fluxo:
 *  - alertas.json NÃO existe: lê TODO o histórico de cada componente, aplica os limites e grava
 *    os alertas (com DataFimAlerta quando o componente já voltou ao normal).
 *  - alertas.json existe: para cada máquina com alertasSemFim > 0, procura o ponto em que o
 *    alerta terminou e preenche DataFimAlerta. Máquinas sem alerta aberto pulam essa etapa e só
 *    têm os pontos novos (posteriores à última verificação) examinados em busca de alertas novos.
 *
 * A lógica é a mesma da versão anterior; mudou apenas a forma de escrever (laços for/if em vez de streams).
 */
public class AlertaStore {

    // ==================================================================
    // ATRIBUTOS
    // ==================================================================

    // Formato das datas de início/fim dos alertas.
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    // Formato da data de última atualização do arquivo.
    private static final DateTimeFormatter DATA_ARQUIVO = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm");

    // Identificação padrão do alerta de possível downtime na instância.
    private static final String COMPONENTE_DOWNTIME = "Instancia";
    private static final String UNIDADE_DOWNTIME = "min";
    private static final int DOWNTIME_PADRAO_MINUTOS = 6;
    private static final ZoneId ZONA_BRASILIA = ZoneId.of("America/Sao_Paulo");
    private static final int TOLERANCIA_CORTE_MINUTOS = 5;

    // Caminho absoluto do alertas.json.
    private final Path arquivo;

    // Lê e grava o alertas.json (ignora chaves desconhecidas).
    private final ObjectMapper mapper;

    // Verdadeiro quando o alertas.json já existia (e não estava vazio) ao iniciar.
    private final Boolean jsonExistia;

    // Conteúdo do alertas.json em memória.
    private final RaizDto raiz;

    // ==================================================================
    // CONSTRUTORES
    // ==================================================================

    /** Abre o alertas.json se ele existir; caso contrário começa com uma estrutura vazia. */
    public AlertaStore(String caminho) throws IOException {
        this.arquivo = Path.of(caminho).toAbsolutePath();
        this.mapper = new ObjectMapper();
        // Ignora chaves que não conhecemos: o arquivo pode ter sido editado por outra ferramenta.
        this.mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

        this.jsonExistia = Files.exists(arquivo) && Files.size(arquivo) > 0;
        if (jsonExistia) {
            this.raiz = mapper.readValue(arquivo.toFile(), RaizDto.class);
        } else {
            this.raiz = new RaizDto();
        }
    }

    // ==================================================================
    // MÉTODOS
    // ==================================================================

    // ------------------------------------------------------------------------------------
    // Fluxo principal
    // ------------------------------------------------------------------------------------

    /** Atualiza o alertas.json com base nas regras e no Gold usando o limite padrão de 6 minutos de downtime. */
    public Resultado atualizar(List<Regra> regras, GoldReader goldReader) throws IOException {
        return atualizar(regras, goldReader, DOWNTIME_PADRAO_MINUTOS, agoraBrasilia());
    }

    /** Atualiza o alertas.json com base nas regras, no Gold e no limite configurado de downtime. */
    public Resultado atualizar(List<Regra> regras, GoldReader goldReader, Integer limiteDowntimeMinutos) throws IOException {
        return atualizar(regras, goldReader, limiteDowntimeMinutos, agoraBrasilia(), false);
    }

    /** Atualiza o alertas.json usando uma data/hora de referência explícita (útil para testes determinísticos). */
    public Resultado atualizar(List<Regra> regras, GoldReader goldReader,
                               Integer limiteDowntimeMinutos, LocalDateTime agora) throws IOException {
        return atualizar(regras, goldReader, limiteDowntimeMinutos, agora, false);
    }

    /** Atualiza o alertas.json com suporte opcional a varredura completa do histórico (--historico). */
    public Resultado atualizar(List<Regra> regras, GoldReader goldReader,
                               Integer limiteDowntimeMinutos, LocalDateTime agora, boolean modoHistorico) throws IOException {
        Resultado resultado = new Resultado();
        LocalDateTime ultimaData = lerData(raiz.getAlertasDias().getData()); // null na primeira execução
        int limiteDowntime = (limiteDowntimeMinutos != null && limiteDowntimeMinutos > 0)
                ? limiteDowntimeMinutos : DOWNTIME_PADRAO_MINUTOS;
        LocalDateTime referenciaAgora = (agora != null) ? agora : agoraBrasilia();

        // Agrupa as regras por máquina (empresa + identificador), mantendo a ordem em que chegaram.
        Map<String, List<Regra>> porMaquina = new LinkedHashMap<>();
        for (Regra regra : regras) {
            String chave = regra.getEmpresaId() + "|" + regra.getIdentificador();
            List<Regra> grupo = porMaquina.get(chave);
            if (grupo == null) {
                grupo = new ArrayList<>();
                porMaquina.put(chave, grupo);
            }
            grupo.add(regra);
        }

        for (List<Regra> grupo : porMaquina.values()) {
            Regra base = grupo.get(0);

            MaquinaDto maquinaExistente = buscarMaquina(base.getIdentificador());
            boolean nova = (maquinaExistente == null);
            boolean incluirHistoricoCompleto = modoHistorico || nova;

            JsonNode gold;
            try {
                gold = goldReader.ler(base.getEmpresaId(), base.getIdentificador(), incluirHistoricoCompleto);
            } catch (IOException e) {
                // IOException: o Gold da máquina não existe (ETL ainda não rodou para ela) ou está ilegível.
                // Esta máquina é pulada neste ciclo, as demais continuam normalmente.
                System.err.println("[AVISO] Sem gold para " + base.getInstancia() + " (" + base.getIdentificador()
                        + "): " + e.getMessage());
                continue;
            }

            MaquinaDto maquina = maquinaExistente;
            if (nova) {
                maquina = new MaquinaDto();
                maquina.setUuid(base.getIdentificador());
                raiz.getAlertasDias().getMaquinas().add(maquina);
            }
            maquina.setEmpresa(base.getEmpresaNome());

            // Máquina nova ou modo --historico: lê todo o histórico (corte nulo). Caso contrário, lê após última verificação.
            LocalDateTime corteBase = incluirHistoricoCompleto ? null : ultimaData;

            for (Regra regra : grupo) {
                Fonte fonte = FonteResolver.para(regra.getComponente(), regra.getUnidade());
                if (fonte == null) {
                    continue;
                }
                processarComponente(maquina, regra, goldReader.serie(gold, fonte), corteBase, resultado);
            }

            if (incluirHistoricoCompleto) {
                detectarDowntimesHistoricos(maquina, gold, goldReader, limiteDowntime);
            }
            processarDowntime(maquina, base, gold, goldReader, limiteDowntime, referenciaAgora, resultado);
        }

        atualizarContadores(referenciaAgora);
        salvar();
        return resultado;
    }

    /**
     * Detecta lacunas (gaps) históricas de telemetria dentro da série cronológica >= limiteDowntime,
     * registrando POSSIVEL_DOWNTIME já encerrado sem disparar notificações de abertura retroativas.
     */
    private void detectarDowntimesHistoricos(MaquinaDto maquina, JsonNode gold,
                                             GoldReader goldReader, int limiteDowntime) {
        List<LocalDateTime> timestamps = goldReader.timestampsSerie(gold);
        if (timestamps.size() < 2) {
            return;
        }
        for (int i = 1; i < timestamps.size(); i++) {
            LocalDateTime anterior = timestamps.get(i - 1);
            LocalDateTime atual = timestamps.get(i);
            long gapMin = Duration.between(anterior, atual).toMinutes();
            if (gapMin >= limiteDowntime) {
                LocalDateTime inicioDt = anterior.plusMinutes(limiteDowntime);
                if (!atual.isAfter(inicioDt)) {
                    continue;
                }
                String inicio = inicioDt.format(TS);
                if (buscarAlerta(maquina, COMPONENTE_DOWNTIME, Nivel.POSSIVEL_DOWNTIME, inicio) != null) {
                    continue;
                }
                AlertaItemDto item = new AlertaItemDto();
                item.setTipoAlerta(Nivel.POSSIVEL_DOWNTIME.name());
                item.setUnidadeGravada(UNIDADE_DOWNTIME);
                item.setComponenteEmAlerta(COMPONENTE_DOWNTIME);
                item.setDataInicioAlerta(inicio);
                item.setDataFimAlerta(atual.format(TS));
                maquina.getAlertas().add(item);
            }
        }
    }

    /**
     * Verifica se a máquina está há limiteDowntime minutos ou mais sem novas atualizações de telemetria.
     * Abre POSSIVEL_DOWNTIME em "Instancia" quando ultrapassar o limite e fecha quando voltar a receber dados.
     */
    private void processarDowntime(MaquinaDto maquina, Regra base, JsonNode gold, GoldReader goldReader,
                                   int limiteDowntime, LocalDateTime agora, Resultado resultado) {
        LocalDateTime ultimoRegistro = goldReader.ultimoRegistro(gold);
        if (ultimoRegistro == null) {
            System.err.println("[AVISO] Sem timestamp de telemetria para avaliar downtime em "
                    + base.getInstancia() + " (" + base.getIdentificador() + ").");
            return;
        }

        AlertaItemDto aberto = alertaDowntimeAberto(maquina);
        Regra regraDowntime = new Regra(
                null,
                base.getEmpresaId(),
                base.getEmpresaNome(),
                base.getInstancia(),
                base.getIdentificador(),
                COMPONENTE_DOWNTIME,
                UNIDADE_DOWNTIME,
                (double) limiteDowntime,
                (double) limiteDowntime,
                base.getJiraUrl(),
                base.getJiraEmail(),
                base.getJiraToken(),
                base.getJiraProjectKey(),
                base.getPadrao());

        LocalDateTime limiteExpirado = ultimoRegistro.plusMinutes(limiteDowntime);
        Boolean emDowntime = !agora.isBefore(limiteExpirado);

        if (emDowntime) {
            if (aberto != null) {
                return; // possível downtime já está aberto: evita duplicidade
            }
            String inicio = limiteExpirado.format(TS);
            if (buscarAlerta(maquina, COMPONENTE_DOWNTIME, Nivel.POSSIVEL_DOWNTIME, inicio) != null) {
                return;
            }

            long minutosSemAtualizacao = Duration.between(ultimoRegistro, agora).toMinutes();
            AlertaItemDto item = new AlertaItemDto();
            item.setTipoAlerta(Nivel.POSSIVEL_DOWNTIME.name());
            item.setUnidadeGravada(UNIDADE_DOWNTIME);
            item.setComponenteEmAlerta(COMPONENTE_DOWNTIME);
            item.setDataInicioAlerta(inicio);
            item.setDataFimAlerta(null);
            maquina.getAlertas().add(item);

            resultado.getAbertos().add(new Evento(regraDowntime, Nivel.POSSIVEL_DOWNTIME, (double) minutosSemAtualizacao));
            return;
        }

        if (aberto != null) {
            LocalDateTime inicio = lerTimestamp(aberto.getDataInicioAlerta());
            LocalDateTime fim = ultimoRegistro;
            if (inicio != null && fim.isBefore(inicio)) {
                fim = agora;
            }
            aberto.setDataFimAlerta(fim.format(TS));
            resultado.getEncerrados().add(new Evento(regraDowntime, Nivel.POSSIVEL_DOWNTIME, 0.0));
        }
    }

    /** Fecha o alerta aberto do componente (se houver) e procura alertas novos na série. */
    private void processarComponente(MaquinaDto maquina, Regra regra, List<Ponto> serie,
                                     LocalDateTime corteBase, Resultado resultado) {
        AlertaItemDto aberto = alertaAbertoDe(maquina, regra.getComponente());
        List<Ponto> pontos = new ArrayList<>();

        if (aberto != null) {
            // Etapa de fechamento: procura o primeiro ponto, depois do início, em que o nível mudou.
            LocalDateTime inicio = lerTimestamp(aberto.getDataInicioAlerta());
            Nivel nivelAberto = nivelDe(aberto.getTipoAlerta());
            if (inicio == null || nivelAberto == null) {
                System.err.println("[AVISO] Alerta aberto com dados inválidos em " + regra.getComponente()
                        + " (" + regra.getInstancia() + "): ignorado neste ciclo.");
                return;
            }

            Ponto fechamento = null;
            Nivel nivelNoFechamento = null;
            for (Ponto ponto : serie) {
                if (!ponto.getTs().isAfter(inicio)) {
                    continue; // só interessam os pontos posteriores ao início do alerta
                }
                Nivel nivel = Avaliador.avaliar(ponto.getValor(), regra.getModerado(), regra.getCritico());
                if (nivel != nivelAberto) {
                    fechamento = ponto;
                    nivelNoFechamento = nivel;
                    break;
                }
            }

            if (fechamento == null) {
                return; // continua aberto: nada a fazer
            }
            aberto.setDataFimAlerta(fechamento.getTs().format(TS));
            if (nivelNoFechamento == Nivel.NORMAL) {
                resultado.getEncerrados().add(new Evento(regra, nivelAberto, 0.0));
            }

            // Depois do fim ainda pode começar um alerta novo (ex.: moderado -> crítico).
            LocalDateTime aPartirDe = fechamento.getTs();
            for (Ponto ponto : serie) {
                if (!ponto.getTs().isBefore(aPartirDe)) {
                    pontos.add(ponto);
                }
            }

        } else if (corteBase != null) {
            // Sem alerta aberto: examina dados novos com margem de tolerância para atraso do ETL, respeitando o fim do próprio componente.
            LocalDateTime corte = maiorFim(maquina, regra.getComponente(), corteBase.minusMinutes(TOLERANCIA_CORTE_MINUTOS));
            for (Ponto ponto : serie) {
                if (ponto.getTs().isAfter(corte)) {
                    pontos.add(ponto);
                }
            }

        } else {
            pontos = serie; // primeira leitura da máquina: histórico completo
        }

        List<Intervalo> intervalos = segmentar(pontos, regra);
        for (Intervalo intervalo : intervalos) {
            String inicio = intervalo.getInicio().format(TS);
            if (buscarAlerta(maquina, regra.getComponente(), intervalo.getNivel(), inicio) != null) {
                continue; // já registrado
            }

            AlertaItemDto item = new AlertaItemDto();
            item.setTipoAlerta(intervalo.getNivel().name());
            item.setUnidadeGravada(regra.getUnidade());
            item.setComponenteEmAlerta(regra.getComponente());
            item.setDataInicioAlerta(inicio);
            if (intervalo.getFim() == null) {
                item.setDataFimAlerta(null);
            } else {
                item.setDataFimAlerta(intervalo.getFim().format(TS));
            }
            maquina.getAlertas().add(item);

            if (intervalo.getFim() == null) {
                resultado.getAbertos().add(new Evento(regra, intervalo.getNivel(), intervalo.getPico()));
            }
        }
    }

    /** Divide a série em trechos contínuos no mesmo nível (moderado ou crítico). */
    private List<Intervalo> segmentar(List<Ponto> pontos, Regra regra) {
        List<Intervalo> resultado = new ArrayList<>();
        Intervalo atual = null;

        boolean regraInvertida = regra.getModerado() != null
                && regra.getCritico() != null
                && regra.getCritico() < regra.getModerado();

        for (Ponto ponto : pontos) {
            Nivel nivel = Avaliador.avaliar(ponto.getValor(), regra.getModerado(), regra.getCritico());

            if (atual != null && atual.getNivel() != nivel) { // o nível mudou: o trecho atual termina aqui
                atual.setFim(ponto.getTs());
                resultado.add(atual);
                atual = null;
            }
            if (nivel != Nivel.NORMAL) {
                if (atual == null) {
                    atual = new Intervalo(nivel, ponto.getTs(), ponto.getValor());
                } else if (regraInvertida ? ponto.getValor() < atual.getPico() : ponto.getValor() > atual.getPico()) {
                    atual.setPico(ponto.getValor()); // guarda o valor mais crítico visto (pico)
                }
            }
        }
        if (atual != null) {
            resultado.add(atual); // ainda aberto
        }
        return resultado;
    }

    // ------------------------------------------------------------------------------------
    // Busca e contadores
    // ------------------------------------------------------------------------------------

    private MaquinaDto buscarMaquina(String uuid) {
        for (MaquinaDto maquina : raiz.getAlertasDias().getMaquinas()) {
            if (uuid.equals(maquina.getUuid())) {
                return maquina;
            }
        }
        return null;
    }

    /** Alerta do componente que ainda não tem data de fim. */
    private AlertaItemDto alertaAbertoDe(MaquinaDto maquina, String componente) {
        for (AlertaItemDto alerta : maquina.getAlertas()) {
            if (alerta.getDataFimAlerta() == null && componente.equals(alerta.getComponenteEmAlerta())) {
                return alerta;
            }
        }
        return null;
    }

    /** Alerta de possível downtime que ainda não tem data de fim. */
    private AlertaItemDto alertaDowntimeAberto(MaquinaDto maquina) {
        for (AlertaItemDto alerta : maquina.getAlertas()) {
            if (alerta.getDataFimAlerta() == null
                    && COMPONENTE_DOWNTIME.equals(alerta.getComponenteEmAlerta())
                    && Nivel.POSSIVEL_DOWNTIME.name().equals(alerta.getTipoAlerta())) {
                return alerta;
            }
        }
        return null;
    }

    /** Procura um alerta já registrado com o mesmo componente, nível e início (evita duplicar). */
    private AlertaItemDto buscarAlerta(MaquinaDto maquina, String componente, Nivel nivel, String inicio) {
        for (AlertaItemDto alerta : maquina.getAlertas()) {
            if (componente.equals(alerta.getComponenteEmAlerta())
                    && nivel.name().equals(alerta.getTipoAlerta())
                    && inicio.equals(alerta.getDataInicioAlerta())) {
                return alerta;
            }
        }
        return null;
    }

    /** Maior entre a base e o fim dos alertas já encerrados deste componente na máquina. */
    private LocalDateTime maiorFim(MaquinaDto maquina, String componente, LocalDateTime base) {
        LocalDateTime maior = base;
        for (AlertaItemDto alerta : maquina.getAlertas()) {
            if (alerta.getDataFimAlerta() == null) {
                continue;
            }
            if (COMPONENTE_DOWNTIME.equals(alerta.getComponenteEmAlerta())
                    || Nivel.POSSIVEL_DOWNTIME.name().equals(alerta.getTipoAlerta())) {
                continue;
            }
            if (componente != null && !componente.equals(alerta.getComponenteEmAlerta())) {
                continue;
            }
            LocalDateTime fim = lerTimestamp(alerta.getDataFimAlerta());
            if (fim != null && (maior == null || fim.isAfter(maior))) {
                maior = fim;
            }
        }
        return maior;
    }

    private static LocalDateTime agoraBrasilia() {
        return ZonedDateTime.now(ZONA_BRASILIA).toLocalDateTime();
    }

    /** Recalcula quantos alertas estão sem fim por máquina e quantas máquinas têm alerta aberto. */
    private void atualizarContadores(LocalDateTime referenciaAgora) {
        Integer comAbertos = 0;
        for (MaquinaDto maquina : raiz.getAlertasDias().getMaquinas()) {
            Integer semFim = 0;
            for (AlertaItemDto alerta : maquina.getAlertas()) {
                if (alerta.getDataFimAlerta() == null) {
                    semFim++;
                }
            }
            maquina.setAlertasSemFim(semFim);
            if (semFim > 0) {
                comAbertos++;
            }
        }
        raiz.getAlertasDias().setMaquinasComAlertasSemFim(comAbertos);
        raiz.getAlertasDias().setData(referenciaAgora.format(DATA_ARQUIVO));
    }

    // ------------------------------------------------------------------------------------
    // Conversões e gravação
    // ------------------------------------------------------------------------------------

    /** Converte o texto "yyyy-MM-dd_HH-mm" em data; devolve null se for vazio ou inválido. */
    private LocalDateTime lerData(String texto) {
        if (texto == null) {
            return null;
        }
        try {
            return LocalDateTime.parse(texto, DATA_ARQUIVO);
        } catch (DateTimeParseException e) {
            // DateTimeParseException: o texto não está no formato yyyy-MM-dd_HH-mm (arquivo editado à mão,
            // por exemplo). Tratamos como "sem data" e o histórico será lido por completo.
            return null;
        }
    }

    /** Converte o texto "yyyy-MM-dd HH:mm:ss" em data; devolve null se for vazio ou inválido. */
    private LocalDateTime lerTimestamp(String texto) {
        if (texto == null) {
            return null;
        }
        try {
            return LocalDateTime.parse(texto, TS);
        } catch (DateTimeParseException e) {
            // DateTimeParseException: o texto não está no formato yyyy-MM-dd HH:mm:ss.
            return null;
        }
    }

    /** Converte o texto do alertas.json em Nivel com if/else (devolve null se não reconhecer o valor). */
    private Nivel nivelDe(String texto) {
        if ("CRITICO".equals(texto)) {
            return Nivel.CRITICO;
        }
        if ("MODERADO".equals(texto)) {
            return Nivel.MODERADO;
        }
        if ("NORMAL".equals(texto)) {
            return Nivel.NORMAL;
        }
        if ("POSSIVEL_DOWNTIME".equals(texto)) {
            return Nivel.POSSIVEL_DOWNTIME;
        }
        return null;
    }

    /** Grava em arquivo temporário e troca, para não corromper o JSON se o processo cair no meio. */
    private void salvar() throws IOException {
        if (arquivo.getParent() != null) {
            Files.createDirectories(arquivo.getParent());
        }
        Path temporario = arquivo.resolveSibling(arquivo.getFileName() + ".tmp");
        mapper.writerWithDefaultPrettyPrinter().writeValue(temporario.toFile(), raiz);
        Files.move(temporario, arquivo, StandardCopyOption.REPLACE_EXISTING);
    }

    // ==================================================================
    // GETTERS & SETTERS
    // ==================================================================

    public Path getArquivo() {
        return arquivo;
    }

    public ObjectMapper getMapper() {
        return mapper;
    }

    public Boolean getJsonExistia() {
        return jsonExistia;
    }

    public RaizDto getRaiz() {
        return raiz;
    }

    // ==================================================================
    // TOSTRING
    // ==================================================================

    @Override
    public String toString() {
        return "AlertaStore{arquivo=" + arquivo
                + ", mapper=" + mapper
                + ", jsonExistia=" + jsonExistia + "}";
    }

}
