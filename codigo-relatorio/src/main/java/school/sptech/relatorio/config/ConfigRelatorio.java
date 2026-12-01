package school.sptech.relatorio.config;

/**
 * Configurações do gerador mensal de relatórios carregadas via variáveis de ambiente.
 */
public class ConfigRelatorio {

    private String dbUrl;
    private String dbUser;
    private String dbPass;
    private String awsBucketGold;
    private String awsRegion;
    private String goldPrefix;
    private String alertasS3Key;
    private String alertasJsonLocal;
    private String goldDirLocal;
    private String saidaLocal;
    private boolean modoOffline;
    private boolean usarBanco;
    private boolean usarS3;

    public static ConfigRelatorio carregar() {
        String host = env("DB_HOST", "localhost");
        String porta = env("DB_PORT", "3306");
        String nome = env("DB_NAME", env("DB_DATABASE", "TrackCommerce"));
        String urlPadrao = "jdbc:mysql://" + host + ":" + porta + "/" + nome
                + "?useSSL=false&allowPublicKeyRetrieval=true&connectTimeout=5000";

        ConfigRelatorio cfg = new ConfigRelatorio();
        cfg.dbUrl = env("DB_URL", urlPadrao);
        cfg.dbUser = env("DB_USER", "root");
        cfg.dbPass = env("DB_PASS", env("DB_PASSWORD", ""));
        cfg.awsBucketGold = env("AWS_BUCKET_GOLD", env("AWS_BUCKET", ""));
        cfg.awsRegion = env("AWS_REGION", env("AWS_DEFAULT_REGION", "us-east-1"));
        cfg.goldPrefix = env("GOLD_PREFIX", "").replaceAll("^/+|/+$", "");
        cfg.alertasS3Key = env("ALERTAS_S3_KEY", "");
        cfg.alertasJsonLocal = env("ALERTAS_JSON_LOCAL", "../codigo-log/track-commerce/gold/alertas.json");
        cfg.goldDirLocal = env("GOLD_DIR_LOCAL", "../../TrackCommerce-Captura/track-commerce/gold");
        cfg.saidaLocal = env("RELATORIOS_SAIDA_LOCAL", "./relatorios-gerados");
        cfg.modoOffline = envBool("MODO_OFFLINE", false);
        cfg.usarBanco = envBool("USAR_BANCO", true);
        cfg.usarS3 = envBool("USAR_S3", true);
        return cfg;
    }

    public boolean bancoAtivo() {
        return !modoOffline && usarBanco;
    }

    public boolean s3Ativo() {
        return !modoOffline && usarS3 && awsBucketGold != null && !awsBucketGold.isBlank();
    }

    private static String env(String chave, String padrao) {
        String val = System.getenv(chave);
        return (val == null || val.trim().isEmpty()) ? padrao : val.trim();
    }

    private static boolean envBool(String chave, boolean padrao) {
        String val = System.getenv(chave);
        if (val == null || val.trim().isEmpty()) return padrao;
        String t = val.trim().toLowerCase();
        if (t.equals("true") || t.equals("1") || t.equals("sim") || t.equals("yes")) return true;
        if (t.equals("false") || t.equals("0") || t.equals("nao") || t.equals("não") || t.equals("no")) return false;
        return padrao;
    }

    public String getDbUrl() { return dbUrl; }
    public String getDbUser() { return dbUser; }
    public String getDbPass() { return dbPass; }
    public String getAwsBucketGold() { return awsBucketGold; }
    public String getAwsRegion() { return awsRegion; }
    public String getGoldPrefix() { return goldPrefix; }
    public String getAlertasS3Key() { return alertasS3Key; }
    public String getAlertasJsonLocal() { return alertasJsonLocal; }
    public void setAlertasJsonLocal(String alertasJsonLocal) { this.alertasJsonLocal = alertasJsonLocal; }
    public String getGoldDirLocal() { return goldDirLocal; }
    public void setGoldDirLocal(String goldDirLocal) { this.goldDirLocal = goldDirLocal; }
    public String getSaidaLocal() { return saidaLocal; }
    public void setSaidaLocal(String saidaLocal) { this.saidaLocal = saidaLocal; }
    public boolean isModoOffline() { return modoOffline; }
    public void setModoOffline(boolean modoOffline) { this.modoOffline = modoOffline; }
}
