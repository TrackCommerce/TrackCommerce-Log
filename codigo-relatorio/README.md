# TrackCommerce — Gerador Mensal de Relatórios (`track-relatorio.jar`)

Projeto Maven separado do motor de alertas (`codigo-log`), responsável por consolidar mensalmente os dados do bucket **S3 Gold** de cada instância monitorada e gerar um relatório em **PDF** via **HTML + CSS 2.1** (`OpenHTMLtoPDF`), salvando o arquivo pronto no S3 Gold para download direto pelo portal Web.

## Estrutura de Saída no S3 Gold

```text
s3://<AWS_BUCKET_GOLD>/<id_empresa>/<identificador_canonico>/relatorios/<YYYY-MM>.pdf
```

Exemplo:
```text
s3://trackcommerce-gold/1/ip100110/relatorios/2026-11.pdf
```

## Compilação (Java 21 + Maven)

```bash
cd TrackCommerce-Log/codigo-relatorio
mvn clean package
```

O JAR executável será gerado em `target/track-relatorio.jar`.

## Variáveis de Ambiente

| Variável | Padrão | Descrição |
|---|---|---|
| `DB_HOST` | `localhost` | Host do MySQL |
| `DB_PORT` | `3306` | Porta do MySQL |
| `DB_NAME` / `DB_DATABASE` | `TrackCommerce` | Nome do banco |
| `DB_USER` | `root` | Usuário do banco |
| `DB_PASS` / `DB_PASSWORD` | `""` | Senha do banco |
| `USAR_BANCO` | `true` | Consulta tabela `instancia` + `empresa` |
| `USAR_S3` | `true` | Lê JSONs e envia PDFs para o S3 Gold |
| `AWS_BUCKET_GOLD` / `AWS_BUCKET` | `""` | Bucket S3 Gold |
| `AWS_REGION` | `us-east-1` | Região AWS |
| `GOLD_PREFIX` | `""` | Prefixo opcional no bucket |
| `ALERTAS_S3_KEY` | `""` | Chave customizada para `alertas.json` |
| `RELATORIOS_SAIDA_LOCAL` | `./relatorios-gerados` | Pasta de saída no modo local/offline |

## Execução Manual e Teste Offline

```bash
# Mês anterior fechado (padrão usado pelo cron)
java -jar target/track-relatorio.jar

# Mês específico
java -jar target/track-relatorio.jar --mes 2026-11

# Teste 100% offline usando alertas.json local
java -jar target/track-relatorio.jar --offline --mes 2026-11 \
  --alertas-local ../codigo-log/track-commerce/gold/alertas.json \
  --saida-local ./relatorios-gerados
```

## Agendamento Mensal no Linux (Cron)

Para executar automaticamente no **dia 1º de cada mês às 02:00** (fechando o mês anterior):

```cron
0 2 1 * * /usr/bin/java -jar /home/ubuntu/TrackCommerce-Log/codigo-relatorio/target/track-relatorio.jar >> /var/log/track-relatorio.log 2>&1
```
