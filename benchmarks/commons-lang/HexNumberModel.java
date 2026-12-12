package example;

import io.aether.model.ValueModel;
import org.apache.commons.lang3.math.NumberUtils;
import java.math.BigInteger;
import java.util.List;
import java.util.regex.Pattern;

/** Grammar for signed hexadecimal integers, with an independent arbitrary-precision oracle. */
public final class HexNumberModel implements ValueModel<String> {
    private static final List<String> START = List.of("+","-","0x","0X","#");
    private static final List<String> PREFIX = List.of("0x","0X","#");
    private static final List<String> DIGITS = List.of("0","9","a","F");
    private static final Pattern LITERAL = Pattern.compile("([+-]?)(?:0[xX]|#)([0-9a-fA-F]{1,2})");

    public String id() { return "apache.commons.lang.signed-hex"; }
    public int version() { return 1; }
    public String initial() { return ""; }
    public List<String> enabled(String input) {
        if (input.isEmpty()) return START;
        if (input.equals("+") || input.equals("-")) return PREFIX;
        var match = LITERAL.matcher(input);
        if (match.matches() && match.group(2).length()==2) return List.of();
        return DIGITS;
    }
    public String apply(String input,String token) { return input+token; }
    public String stateKey(String input) { return input; }

    public Check observe(String input) {
        var match = LITERAL.matcher(input);
        String rule="hexadecimal-numeric-value";
        if (!match.matches()) return new Check(rule,Verdict.UNKNOWN,"complete numeric literal",input);
        var expected=new BigInteger(match.group(2),16);
        if (match.group(1).equals("-")) expected=expected.negate();
        String actual;
        try { actual=NumberUtils.createNumber(input).toString(); }
        catch(NumberFormatException invalid) { actual="NumberFormatException"; }
        return new Check(rule,expected.toString().equals(actual)?Verdict.PASS:Verdict.FAIL,expected.toString(),actual);
    }
}
