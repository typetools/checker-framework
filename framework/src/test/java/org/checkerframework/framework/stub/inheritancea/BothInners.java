package org.checkerframework.framework.stub.inheritancea;

import org.checkerframework.framework.stub.inheritanceb.I;

/**
 * A class that inherits a member type {@code Inner} both from {@link Base}, whose {@code Inner} is
 * package-private, and from {@link I}. Only {@code I.Inner} is accessible outside this package.
 * Used by {@code ToIndexFileConverterTest}.
 */
public class BothInners extends Base implements I {}
