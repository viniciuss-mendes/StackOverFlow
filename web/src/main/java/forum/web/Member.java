package forum.web;

import java.io.Serializable;

/** Who is signed in, as kept in the session. */
record Member(int id, String name) implements Serializable {}
