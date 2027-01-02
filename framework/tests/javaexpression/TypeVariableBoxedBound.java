package javaexpression;

import java.util.ArrayList;
import java.util.List;
import org.checkerframework.framework.testchecker.javaexpression.qual.FlowExp;

public class TypeVariableBoxedBound<T extends Integer, B extends Boolean> {

  void sum(T t, int j, @FlowExp("#1+#2") String s) {
    @FlowExp("t+j") String q = s;
  }

  void negationSum(T t, int j, @FlowExp("-#1+#2") String s) {
    @FlowExp("-t+j") String q = s;
  }

  void and(B b, boolean c, @FlowExp("#1&&#2") String s) {
    @FlowExp("b&&c") String q = s;
  }

  // The operands of && and || must be boolean, even after unboxing.
  void andNumeric(T t) {
    // :: error: [expression.unparsable]
    @FlowExp("t && 1") Object o = null;
  }

  // Reference equality does not unbox its operands, so their reference types must be compatible.
  void referenceEquality(Integer i, Long l) {
    // :: error: [expression.unparsable]
    @FlowExp("i == l") Object o = null;
  }

  // Reference equality requires only that a cast can convert one operand's type to the other's,
  // not that one type is a subtype of the other.
  <U, V> void referenceEqualityCastable(
      U u, V v, ArrayList<String> a, Runnable r, @FlowExp("#1==#2") String s) {
    @FlowExp("u==v") String q = s;
    @FlowExp("a == r") Object o = null;
  }

  // Each call's return type is a distinct captured type variable, and neither is a subtype of the
  // other, but a cast can convert one to the other.
  void referenceEqualityCaptured(List<?> list) {
    @FlowExp("list.get(0) == list.get(0)") Object o = null;
  }

  void shiftChar(Character c, long d, @FlowExp("#1<<#2") String s) {
    @FlowExp("c<<d") String q = s;
  }
}
