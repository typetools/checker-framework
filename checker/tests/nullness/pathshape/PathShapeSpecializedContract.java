// The Path Shape Checker checks a class that mentions no Path or File type and writes no path shape
// qualifier, if the class uses a member whose type has a path shape qualifier only when viewed as a
// member of the receiver's type, or uses a generic class whose type parameter has a path shape
// bound.

import org.checkerframework.checker.nullness.qual.HasName;
import org.checkerframework.checker.nullness.qual.Nullable;

public class PathShapeSpecializedContract {
  static class Box<T> {
    @Nullable T value;

    void put(T t) {}
  }

  static class NamedBox extends Box<@HasName Object> {}

  static class RequiresNamed<T extends @HasName Object> {}

  interface Maker<T> {
    T make();
  }

  interface NamedMaker extends Maker<@HasName Object> {}
}

class PathShapeSpecializedContractInvocation {
  void m(PathShapeSpecializedContract.NamedBox box) {
    // :: error: (argument)
    box.put(new Object());
  }
}

class PathShapeSpecializedContractField {
  void m(PathShapeSpecializedContract.NamedBox box) {
    // :: error: (assignment)
    box.value = new Object();
  }
}

class PathShapeSpecializedContractImplicitReceiver extends PathShapeSpecializedContract.NamedBox {
  void m() {
    // :: error: (argument)
    put(new Object());
  }
}

class PathShapeSpecializedContractLambda {
  // :: error: (return)
  PathShapeSpecializedContract.NamedMaker m = () -> new Object();
}

// The qualifier is written only in a cast of the receiver.
class PathShapeSpecializedContractCastReceiver {
  @SuppressWarnings("unchecked")
  void m(Object box) {
    // :: error: (argument)
    ((PathShapeSpecializedContract.Box<@HasName Object>) box).put(new Object());
  }
}

// The qualifier is written only in a type argument of a supertype of the variable's type.
class PathShapeSpecializedContractSupertype {
  void m(PathShapeSpecializedContract.NamedBox box, SubNamedBox subBox) {
    // :: error: (assignment)
    PathShapeSpecializedContract.Box<Object> b1 = box;
    // :: error: (assignment)
    PathShapeSpecializedContract.Box<Object> b2 = subBox;
  }

  static class SubNamedBox extends PathShapeSpecializedContract.NamedBox {}
}

class PathShapeSpecializedContractBound {
  // :: error: (type.argument)
  PathShapeSpecializedContract.@Nullable RequiresNamed<Object> field;
}
