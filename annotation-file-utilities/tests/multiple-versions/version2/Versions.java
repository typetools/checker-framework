package org.checkerframework.afu.annotator.tests;

import java.lang.annotation.ElementType;
import java.lang.annotation.Target;

// This is version 2 of the class.  See ../Makefile.
public class Versions {

  class UnboundedThenInterface<T extends Comparable<T>> {}

  class UnboundedThenClass<T extends Number> {}

  class InterfaceThenUnbounded<T> {}

  class InterfaceThenInterface<T extends Comparable<T>> {}

  class InterfaceThenClass<T extends Number> {}

  class ClassThenUnbounded<T> {}

  class ClassThenInterface<T extends Comparable<T>> {}
}

@Target(ElementType.TYPE_USE)
@interface VersionsA {}
