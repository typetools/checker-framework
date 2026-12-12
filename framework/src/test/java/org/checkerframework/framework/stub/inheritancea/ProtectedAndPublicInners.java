package org.checkerframework.framework.stub.inheritancea;

import org.checkerframework.framework.stub.inheritanceb.I;

/**
 * A class that inherits a member type {@code Inner} both from {@link ProtectedBase}, whose {@code
 * Inner} is protected, and from {@link I}. Outside this package, only {@code I.Inner} is accessible
 * except in a subclass of {@link ProtectedBase}. Used by {@code ToIndexFileConverterTest}.
 */
public class ProtectedAndPublicInners extends ProtectedBase implements I {}
