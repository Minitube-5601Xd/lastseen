package me.josema.horror.encounter;

import java.util.UUID;

/**
 * Un encuentro en curso. El {@link SessionRunner} llama a {@link #tick()} cada tick
 * desde el hilo principal. {@link #end()} debe ser idempotente y dejarlo todo limpio
 * (entidades fuera, bloques falsos restaurados, tiempos del cliente reseteados).
 */
public interface Session {

    /** Jugador al que pertenece (puede ser null en sesiones globales). */
    UUID owner();

    /** Nombre corto para debug. */
    String name();

    /** @return true si sigue viva. */
    boolean tick();

    void end();

    /** Estado legible para /lastseen debug (ruta, método, fallos...). */
    default String status() { return ""; }
}
