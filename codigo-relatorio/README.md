# TrackCommerce — Gerador Mensal Consolidado de Relatórios (`track-relatorio.jar`)

Projeto Maven separado do motor de alertas (`codigo-log`), responsável por consolidar mensalmente os dados do bucket **S3 Gold** de **todos os servidores de cada empresa** e gerar **1 relatório executivo em PDF por empresa** via **HTML + CSS 2.1** (`OpenHTMLtoPDF`), salvando o arquivo pronto no S3 Gold para download direto pelo portal Web.

## Conteúdo do Relatório Consolidado

- **Página 1 (Visão Executiva da Frota — Gestor):** Farol de saúde da frota, distribuição dos servidores, 5 mini-faróis (CPU, RAM, Disco, Rede e Indisponibilidade/Downtime), KPIs de disponibilidade/downtime/alertas/MTTR, **Impacto Financeiro e Perdas por Downtime em US$** (cruzamento de `pricing_history.json` + `valor_por_established` + `POSSIVEL_DOWNTIME` seguindo as fórmulas do `pricing.py`) e 2 gráficos Waffle 10×10.
- **Página 2 (Ranking & Financeiro por Servidor):** **Top 5 instâncias com mais alertas totalizados**, tabela de downtime e perdas financeiras por servidor (US$) e síntese executiva com ações recomendadas.
- **Página 3 (Anexo Operacional):** Resumo consolidado por componente e principais incidentes de downtime/críticos do mês.

## Estrutura de Saída no S3 Gold

```text
s3://<AWS_BUCKET_GOLD>/<id_empresa>/relatorios/<YYYY-MM>.pdf
```

Exemplo:
```text
s3://trackcommerce-gold/1/relatorios/2026-11.pdf
```

## Compilação (Java 21 + Maven)

```bash
cd TrackCommerce-Log/codigo-relatorio
mvn clean package
```

O JAR executável será gerado em `target/track-relatorio.jar`.

## Execução Manual e Teste Offline

```bash
# Mês anterior fechado (padrão usado pelo cron)
java -jar target/track-relatorio.jar

# Mês específico
java -jar target/track-relatorio.jar --mes 2026-11

# Teste 100% offline usando arquivos locais
java -jar target/track-relatorio.jar --offline --mes 2026-11 \
  --alertas-local ./alertas.json \
  --gold-local ./gold \
  --saida-local ./relatorios-gerados
```

## Agendamento Mensal no Linux (Cron)

Para executar automaticamente no **dia 1º de cada mês às 02:00** (fechando o mês anterior):

```cron
0 2 1 * * /usr/bin/java -jar /home/ubuntu/TrackCommerce-Log/codigo-relatorio/target/track-relatorio.jar >> /var/log/track-relatorio.log 2>&1
```
