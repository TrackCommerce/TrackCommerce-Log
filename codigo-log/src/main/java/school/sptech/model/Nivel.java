package school.sptech.model;

/**
 * Estado de um componente ou instância em relação aos limites configurados.
 *
 * NORMAL            -> abaixo do limite moderado (não gera alerta)
 * MODERADO          -> igual ou acima do limite moderado e abaixo do crítico
 * CRITICO           -> igual ou acima do limite crítico
 * POSSIVEL_DOWNTIME -> instância sem novas atualizações de telemetria dentro do limite configurado
 */
public enum Nivel {
    NORMAL, MODERADO, CRITICO, POSSIVEL_DOWNTIME
}
