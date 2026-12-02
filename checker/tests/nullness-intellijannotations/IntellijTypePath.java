// warning: Ignoring annotation @org.jetbrains.annotations.Nullable on item 'java.lang.String
// java.lang.String[] split(java.lang.String)' in annotations.xml: type paths, such as
// typePath="/[]", are not supported

// Tests that an annotations.xml annotation with a typePath attribute, which annotates a type within
// the item's type, is not applied to the item's own type.

public class IntellijTypePath {

  // The annotation applies to the array's component type, not to the array.
  int splitLength(String s) {
    return s.split(",").length;
  }
}
