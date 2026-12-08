package com.reqpilot.reqpilot_ai.agent;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * Collects contract violations while an agent maps a raw model answer. Shared by the agents'
 * output mappers so that violations read the same everywhere.
 *
 * <p>Messages name fields, indexes and ids that already matched their format, never free model
 * text: they may be logged and fed into a corrective retry prompt.
 */
public final class OutputChecks {

	private final int maxItemsPerList;

	private final Set<String> reservedIds;

	private final List<String> violations = new ArrayList<>();

	/**
	 * @param maxItemsPerList upper bound for every list in the answer
	 * @param reservedIds ids of existing requirements, which generated ids must not reuse
	 */
	public OutputChecks(int maxItemsPerList, Set<String> reservedIds) {
		this.maxItemsPerList = maxItemsPerList;
		this.reservedIds = Set.copyOf(reservedIds);
	}

	public void add(String violation) {
		violations.add(violation);
	}

	public boolean hasViolations() {
		return !violations.isEmpty();
	}

	/** Number of violations so far; compare before and after checking one item. */
	public int count() {
		return violations.size();
	}

	public List<String> violations() {
		return List.copyOf(violations);
	}

	public <T> List<T> requireList(@Nullable List<T> list, String field) {
		if (list == null) {
			violations.add(field + " is missing");
			return List.of();
		}
		return optionalList(list, field);
	}

	public <T> List<T> optionalList(@Nullable List<T> list, String field) {
		if (list == null) {
			return List.of();
		}
		if (list.size() > maxItemsPerList) {
			violations.add(field + " has " + list.size() + " items, at most " + maxItemsPerList + " are allowed");
			return List.of();
		}
		return list;
	}

	public boolean requireItem(@Nullable Object item, String path) {
		if (item == null) {
			violations.add(path + " is missing");
			return false;
		}
		return true;
	}

	public @Nullable String requireText(@Nullable String value, String path) {
		if (value == null || value.isBlank()) {
			violations.add(path + " is missing");
			return null;
		}
		return value.strip();
	}

	/** Checks format, reserved ids and uniqueness; registers the id in {@code taken}. */
	public @Nullable String requireId(@Nullable String value, Pattern format, String path, Set<String> taken) {
		String id = requireText(value, path + ".id");
		if (id == null) {
			return null;
		}
		if (!format.matcher(id).matches()) {
			violations.add(path + ".id must match " + format.pattern());
			return null;
		}
		if (reservedIds.contains(id)) {
			violations.add(path + ".id " + id + " is already the id of an existing requirement");
			return null;
		}
		if (!taken.add(id)) {
			violations.add(path + ".id duplicates " + id);
			return null;
		}
		return id;
	}

	/** A mandatory reference to one item defined in {@code parentIds}. */
	public @Nullable String requireParent(@Nullable String value, Set<String> parentIds, String path) {
		String id = requireText(value, path);
		if (id != null && !parentIds.contains(id)) {
			violations.add(path + " does not refer to a defined item");
			return null;
		}
		return id;
	}

	public <E extends Enum<E>> @Nullable E parseEnum(Class<E> type, @Nullable String value, String path) {
		String text = requireText(value, path);
		if (text == null) {
			return null;
		}
		for (E constant : type.getEnumConstants()) {
			if (constant.name().equalsIgnoreCase(text)) {
				return constant;
			}
		}
		violations.add(path + " must be one of " + List.of(type.getEnumConstants()));
		return null;
	}

	/** Optional list of references to {@code known} ids; duplicates are dropped, order is kept. */
	public List<String> knownIds(@Nullable List<String> ids, Set<String> known, String path) {
		if (ids == null) {
			return List.of();
		}
		Set<String> result = new LinkedHashSet<>();
		for (int i = 0; i < ids.size(); i++) {
			String id = ids.get(i) == null ? null : ids.get(i).strip();
			if (id == null || !known.contains(id)) {
				violations.add(path + "[" + i + "] is not a known id");
			}
			else {
				result.add(id);
			}
		}
		return List.copyOf(result);
	}

	/** Removes a leading keyword the field must not repeat (e.g. "Given ") and trailing punctuation. */
	public static @Nullable String stripKeyword(@Nullable String value, String keyword) {
		if (value == null) {
			return null;
		}
		String cleaned = value.strip();
		if (cleaned.regionMatches(true, 0, keyword, 0, keyword.length())) {
			cleaned = cleaned.substring(keyword.length()).strip();
		}
		cleaned = cleaned.replaceAll("[\\s.,;]+$", "");
		return cleaned.isEmpty() ? value.strip() : cleaned;
	}

}
