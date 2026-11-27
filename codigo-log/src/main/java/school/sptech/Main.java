package school.sptech;

// Spring JDBC: DataAccessException é a exceção lançada em qualquer falha de acesso ao banco de dados.
import org.springframework.dao.DataAccessException;

// java.io / java.nio / java.util: exceção de I/O, caminhos e coleções em memória.
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import school.sptech.cliente.S3Provider;

// Importando classes do próprio projeto (cada uma tem a sua responsabilidade explicada no topo do arquivo).
import school.sptech.cliente.DBConnectionProvider;
import school.sptech.cliente.Jira;
import school.sptech.config.Config;
import school.sptech.model.Evento;
import school.sptech.model.Nivel;
import school.sptech.model.Regra;
import school.sptech.model.Resultado;
import school.sptech.service.AlertaPadraoRepository;
import school.sptech.service.AlertaStore;
import school.sptech.service.GoldReader;
import school.sptech.service.RegraLocalService;
import school.sptech.service.RegraRepository;
import school.sptech.util.Formatador;

/**
 * Ponto de entrada do Track Commerce - Alertas.
 *
 * Lê o JSON Gold gerado pelo ETL, compara cada métrica com os limites de alerta e gera/atualiza o
 * arquivo alertas.json. Opcionalmente abre chamados no Jira.
 *
 * Como executar:
 *   java -jar track-alertas.jar            -> executa UM ciclo e termina (use com cron/systemd)
 *   java -jar track-alertas.jar --loop     -> executa a cada INTERVALO_MINUTOS
 *   java -jar track-alertas.jar --offline  -> não usa banco, S3 nem Jira (só a pasta local)
 *   java -jar track-alertas.jar --local --gold-dir=<pasta> --alertas-dir=<pasta>
 *                                          -> teste local apontando pastas de leitura e gravação
 *
 * Todas as integrações são opcionais: se o MySQL, o S3, o Jira estiverem desligados ou
 * inacessíveis, o programa avisa no console e continua com o que tiver disponível.
 *
 * Classe sem atributos: só tem métodos estáticos.
 */
public class Main {

    public static void main(String[] args) {
        Config config = Config.carregar();
        Boolean modoLoop = false;
        Boolean modoLocal = false;
        Boolean goldDirInformado = false;
        Boolean silverDirInformado = false;
        Boolean alertasDirInformado = false;

        // Lê os argumentos da linha de comando para execução do arquivo.
        for (Integer i = 0; i < args.length; i++) {
            String arg = args[i];
            if (arg.equals("--loop")) {
                modoLoop = true;
            } else if (arg.equals("--offline")) {
                config.setModoOffline(true);
            } else if (arg.equals("--local")) {
                modoLocal = true;
                config.setModoOffline(true);
            } else if (arg.equals("--help") || arg.equals("-h")) {
                imprimirAjuda();
                return;
            } else if (arg.startsWith("--gold-dir=")) {
                config.setGoldDirLocal(arg.substring("--gold-dir=".length()));
                goldDirInformado = true;
            } else if (arg.equals("--gold-dir") && i + 1 < args.length) {
                config.setGoldDirLocal(args[++i]);
                goldDirInformado = true;
            } else if (arg.startsWith("--silver-dir=")) {
                config.setSilverDirLocal(arg.substring("--silver-dir=".length()));
                silverDirInformado = true;
            } else if (arg.equals("--silver-dir") && i + 1 < args.length) {
                config.setSilverDirLocal(args[++i]);
                silverDirInformado = true;
            } else if (arg.startsWith("--alertas-dir=")) {
                config.setAlertasDirLocal(arg.substring("--alertas-dir=".length()));
                alertasDirInformado = true;
            } else if (arg.equals("--alertas-dir") && i + 1 < args.length) {
                config.setAlertasDirLocal(args[++i]);
                alertasDirInformado = true;
            } else if (arg.startsWith("--downtime-minutos=")) {
                aplicarDowntimeMinutos(config, arg.substring("--downtime-minutos=".length()));
            } else if (arg.equals("--downtime-minutos") && i + 1 < args.length) {
                aplicarDowntimeMinutos(config, args[++i]);
            } else {
                System.err.println("[AVISO] Argumento desconhecido ignorado: " + arg);
            }
        }

        if (modoLocal && !goldDirInformado && Formatador.textoVazio(System.getenv("GOLD_DIR_LOCAL"))) {
            String dirLocal = resolverGoldLocalPadrao(config.getGoldDirLocal());
            config.setGoldDirLocal(dirLocal);
            goldDirInformado = true;
        }

        if (goldDirInformado) {
            if (!silverDirInformado && Formatador.textoVazio(System.getenv("SILVER_DIR_LOCAL"))) {
                config.setSilverDirLocal(Path.of(config.getGoldDirLocal()).resolveSibling("silver").toString());
            }
            if (!alertasDirInformado && Formatador.textoVazio(System.getenv("ALERTAS_DIR_LOCAL"))) {
                config.setAlertasDirLocal(config.getGoldDirLocal());
            }
        }

        if (config.getModoOffline()) {
            System.out.println("[MODO OFFLINE] Banco, S3, Jira desativados.");
            System.out.println("[MODO LOCAL] Gold: " + config.getGoldDirLocal()
                    + " | Silver: " + config.getSilverDirLocal()
                    + " | Alertas: " + config.getAlertasDirLocal() + "/<empresa>/alertas.json");
        }

        if (!modoLoop) {
            executarCiclo(config);
            return;
        }

        // Modo --loop: repete o ciclo e espera o intervalo configurado entre uma execução e outra.
        while (true) {
            executarCiclo(config);
            try {
                Long esperaMilissegundos = config.getIntervaloMinutos() * 60L * 1000L;
                Thread.sleep(esperaMilissegundos);
            } catch (InterruptedException e) {
                // InterruptedException: lançada quando alguém pede para a thread parar durante a espera
                // (ex.: Ctrl+C ou encerramento do serviço). Restauramos o sinal e saímos do laço.
                Thread.currentThread().interrupt();
                System.out.println("Agendamento interrompido. Encerrando.");
                break;
            }
        }
    }

    private static void aplicarDowntimeMinutos(Config config, String texto) {
        try {
            int minutos = Integer.parseInt(texto.trim());
            if (minutos > 0) {
                config.setTelemetriaMaxMinutos(minutos);
            } else {
                System.err.println("[AVISO] --downtime-minutos deve ser maior que zero. Mantendo: "
                        + config.getTelemetriaMaxMinutos());
            }
        } catch (NumberFormatException e) {
            System.err.println("[AVISO] --downtime-minutos inválido (\"" + texto + "\"). Mantendo: "
                    + config.getTelemetriaMaxMinutos());
        }
    }

    private static String resolverGoldLocalPadrao(String atual) {
        if (Files.isDirectory(Path.of("./track-commerce/gold"))) {
            return "./track-commerce/gold";
        }
        if (Files.isDirectory(Path.of("../../TrackCommerce-Captura/track-commerce/gold"))) {
            return "../../TrackCommerce-Captura/track-commerce/gold";
        }
        if (Files.isDirectory(Path.of(atual))) {
            return atual;
        }
        return "./track-commerce/gold";
    }

    private static void imprimirAjuda() {
        System.out.println("Uso: java -jar track-alertas.jar [opções]");
        System.out.println("  --loop                     Executa em ciclos a cada INTERVALO_MINUTOS");
        System.out.println("  --offline                  Desativa Banco, S3 e Jira");
        System.out.println("  --local                    Ativa modo teste local (equivalente a --offline com resolução local de pastas)");
        System.out.println("  --gold-dir=<pasta>         Define a pasta local de leitura do Gold");
        System.out.println("  --silver-dir=<pasta>       Define a pasta local de leitura do Silver");
        System.out.println("  --alertas-dir=<pasta>      Define a pasta base local para gravar <empresa>/alertas.json");
        System.out.println("  --downtime-minutos=<N>     Define o limite em minutos para POSSIVEL_DOWNTIME (padrão: 9)");
    }

    /** Ciclos: carregam as regras, atualizam o alertas.json por empresa e notificam. */
    static void executarCiclo(Config config) {
        System.out.println("Iniciando ciclo de alertas");

        try {
            GoldReader goldReader = new GoldReader(config);
            AlertaPadraoRepository alertaPadraoRepository = new AlertaPadraoRepository(config);
            Jira jira = new Jira();

            // 1) Regras: do banco (quando disponível) ou dos alertas padrão aplicados às máquinas locais.
            List<Regra> regras = obterRegras(config, goldReader, alertaPadraoRepository);
            Integer comPadrao = 0;
            for (Regra regra : regras) {
                if (regra.getPadrao()) {
                    comPadrao++;
                }
            }
            System.out.println(regras.size() + " regra(s) ativa(s), " + comPadrao
                    + " com limites padrão (downtime: " + config.getTelemetriaMaxMinutos() + " min)");

            Map<String, List<Regra>> porEmpresa = agruparPorEmpresa(regras);
            if (porEmpresa.isEmpty()) {
                System.out.println("[INFO] Nenhuma máquina encontrada para gerar alertas.");
                System.out.println("Ciclo finalizado");
                return;
            }

            S3Provider s3Historico = config.s3Ativo() ? new S3Provider(config) : null;

            // 2) Atualiza o alertas.json de cada empresa (no mesmo arquivo dos alertas de componentes).
            for (Map.Entry<String, List<Regra>> entrada : porEmpresa.entrySet()) {
                String pastaEmpresa = entrada.getKey();
                List<Regra> regrasEmpresa = entrada.getValue();
                Path arquivoEmpresa = config.caminhoAlertasEmpresa(pastaEmpresa);
                String chaveS3Empresa = config.chaveAlertasS3Empresa(pastaEmpresa);

                if (s3Historico != null) {
                    boolean encontrado = s3Historico.baixarSeExistir(
                            config.getAwsBucket(), chaveS3Empresa, arquivoEmpresa);
                    System.out.println(encontrado
                            ? "[S3] Histórico recuperado (" + pastaEmpresa + ")"
                            : "[S3] Histórico ainda não existe (" + pastaEmpresa + ")");
                }

                AlertaStore store = new AlertaStore(arquivoEmpresa.toString());
                if (store.getJsonExistia()) {
                    System.out.println("[" + pastaEmpresa + "] alertas.json encontrado: verificando alertas sem fim e dados novos");
                } else {
                    System.out.println("[" + pastaEmpresa + "] alertas.json não existe: lendo todo o histórico disponível");
                }

                Resultado resultado = store.atualizar(regrasEmpresa, goldReader, config.getTelemetriaMaxMinutos());
                System.out.println("[" + pastaEmpresa + "] " + resultado.getAbertos().size() + " alerta(s) aberto(s) e "
                        + resultado.getEncerrados().size() + " encerrado(s) -> " + store.getArquivo());

                // 3) Notificações (Jira) - só para alertas que abriram e para os que normalizaram.
                for (Evento evento : resultado.getAbertos()) {
                    notificarAbertura(evento, config, jira);
                }
                for (Evento evento : resultado.getEncerrados()) {
                    System.out.println("[NORMALIZADO] " + evento.getRegra().getComponente() + " em " + evento.getRegra().getInstancia());
                }
                if (s3Historico != null) {
                    s3Historico.enviarJson(config.getAwsBucket(), chaveS3Empresa, store.getArquivo());
                    System.out.println("[S3] Histórico publicado: " + chaveS3Empresa);
                }
            }
        } catch (IOException e) {
            // IOException: falha ao ler/gravar o alertas.json (arquivo corrompido, sem permissão, disco cheio).
            System.err.println("[ERRO] Falha ao acessar o alertas.json: " + e.getMessage());
        } catch (RuntimeException e) {
            // RuntimeException: qualquer erro inesperado de programação/dados. É capturada para que, no
            // modo --loop, um ciclo com problema não derrube o agendamento dos próximos ciclos.
            System.err.println("[ERRO] Falha geral no ciclo: " + e.getMessage());
        }
        System.out.println("Ciclo finalizado");
    }

    private static Map<String, List<Regra>> agruparPorEmpresa(List<Regra> regras) {
        Map<String, List<Regra>> porEmpresa = new LinkedHashMap<>();
        for (Regra regra : regras) {
            String empresaId = regra.getEmpresaId();
            String pastaEmpresa = Formatador.textoVazio(empresaId) ? "local" : GoldReader.nomeSeguro(empresaId);
            List<Regra> grupo = porEmpresa.get(pastaEmpresa);
            if (grupo == null) {
                grupo = new ArrayList<>();
                porEmpresa.put(pastaEmpresa, grupo);
            }
            grupo.add(regra);
        }
        return porEmpresa;
    }

    /**
     * Escolhe a origem das regras:
     *  - banco ativo e acessível -> regras do MySQL (componentes sem parâmetro recebem o alerta padrão);
     *  - banco desligado ou fora do ar -> alertas padrão aplicados a cada máquina encontrada no Gold local.
     */
    private static List<Regra> obterRegras(Config config, GoldReader goldReader,
                                           AlertaPadraoRepository alertaPadraoRepository) {
        if (config.bancoAtivo()) {
            DBConnectionProvider dbConnectionProvider = new DBConnectionProvider(config);
            try {
                return new RegraRepository(dbConnectionProvider, alertaPadraoRepository).carregarRegras();
            } catch (DataAccessException e) {
                // DataAccessException: o Spring converte qualquer falha do banco (servidor fora do ar,
                // senha errada, tabela inexistente...) nesta exceção. Seguimos sem banco, em vez de parar.
                System.err.println("[AVISO BD] Banco indisponível, usando alertas padrão com o Gold local: "
                        + e.getMessage());
            } finally {
                dbConnectionProvider.fechar(); // sempre libera o pool, deu certo ou não
            }
        } else {
            System.out.println("[INFO] Banco desativado: usando alertas padrão com o Gold local.");
        }

        return new RegraLocalService(goldReader, alertaPadraoRepository).gerarRegras();
    }

    /** Alerta novo: abre issue no Jira quando configurado. */
    private static void notificarAbertura(Evento evento, Config config, Jira jira) {
        Regra regra = evento.getRegra();
        String chaveJira = null;

        if (config.jiraAtivo() && regra.temJira()) {
            try {
                chaveJira = jira.criarIssue(regra, evento.getNivel(), evento.getValor());
            } catch (IOException | InterruptedException | IllegalArgumentException e) {
                // IOException: Jira fora do ar, sem internet ou resposta diferente de "criado" (401, 400...).
                // InterruptedException: a thread foi interrompida durante a requisição.
                // IllegalArgumentException: a URL do Jira cadastrada no banco é inválida.
                // Em todos os casos o alerta continua válido; só não haverá chamado no Jira.
                System.err.println("[AVISO] Jira indisponível (" + regra.getInstancia() + "): "
                        + e.getClass().getSimpleName() + " - " + e.getMessage());
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
            }
        } else {
            System.out.println("[JIRA DESATIVADO] Chamado que seria criado: [" + evento.getNivel().name() + "] "
                    + regra.getComponente() + " em " + regra.getInstancia());
        }

        if (chaveJira != null) {
            System.out.println("[JIRA] Chamado criado: " + chaveJira);
        }
    }
}
