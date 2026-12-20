package forum.storage;

import java.util.OptionalLong;

/**
 * The steps of a lookup in an extendible hash.
 *
 * @param globalDepth how many low bits of the key choose the directory entry
 * @param entry the chosen directory entry
 * @param bucket number of the bucket that the entry points to
 * @param localDepth how many low bits the keys of the bucket have in common
 * @param position what the bucket holds for the key: where its record is
 */
public record HashLookup(
        int key,
        int globalDepth,
        int entry,
        long bucket,
        int localDepth,
        int used,
        int capacity,
        OptionalLong position) {}
