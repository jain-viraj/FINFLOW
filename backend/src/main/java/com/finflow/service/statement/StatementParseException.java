package com.finflow.service.statement;

public class StatementParseException extends RuntimeException {
    private final String code;
    public StatementParseException(String code, String message) {
        super(message);
        this.code = code;
    }
    public String code() { return code; }
}
