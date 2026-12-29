// Casts from an array of a type variable.
public class TypeVariableArrayCast {
  // A cast from T[] to T[] is checked.
  <T> T[] identityArrayCast(T[] a) {
    return (T[]) a;
  }
}
