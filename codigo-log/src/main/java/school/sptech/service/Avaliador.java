package school.sptech.service;

import school.sptech.model.Nivel;

/**
 * Regra pura de negócio: recebe um valor e os limites e devolve o nível do alerta.
 *
 * Classe sem atributos: só tem método estático, por isso não há getters/setters nem toString.
 */
public final class Avaliador {

    // ==================================================================
    // CONSTRUTORES
    // ==================================================================

    /** Construtor privado: a classe não deve ser instanciada. */
    private Avaliador() {
    }

    // ==================================================================
    // MÉTODOS
    // ==================================================================

    /**
     * Compara o valor com os limites. Suporta tanto limites crescentes (critico >= moderado, ex.: CPU 70/85%)
     * quanto decrescentes (critico < moderado, ex.: Conexões ESTABLISHED 60/40%).
     */
    public static Nivel avaliar(Double valor, Double moderado, Double critico) {
        if (valor == null || moderado == null || critico == null) {
            return Nivel.NORMAL;
        }
        if (critico < moderado) {
            if (valor <= critico) {
                return Nivel.CRITICO;
            }
            if (valor <= moderado) {
                return Nivel.MODERADO;
            }
            return Nivel.NORMAL;
        }
        if (valor >= critico) {
            return Nivel.CRITICO;
        }
        if (valor >= moderado) {
            return Nivel.MODERADO;
        }
        return Nivel.NORMAL;
    }
}
