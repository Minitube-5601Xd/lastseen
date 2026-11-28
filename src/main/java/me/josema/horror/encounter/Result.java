package me.josema.horror.encounter;

/** Resultado de intentar un encuentro. El mensaje se muestra en las pruebas y en debug. */
public record Result(boolean ok, String message) {

    public static Result ok(String detail) { return new Result(true, detail); }

    public static Result fail(String reason) { return new Result(false, reason); }
}
