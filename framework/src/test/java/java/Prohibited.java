package java;

/**
 * A class whose package name begins with {@code java}, so the class loader refuses to load it and
 * throws a {@code SecurityException}. Used by {@code ToIndexFileConverterTest}.
 */
public class Prohibited {}
