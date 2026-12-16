/**
 * The MIT License
 *
 * Copyright (C) 2026 Asterios Raptis
 *
 * Permission is hereby granted, free of charge, to any person obtaining
 * a copy of this software and associated documentation files (the
 * "Software"), to deal in the Software without restriction, including
 * without limitation the rights to use, copy, modify, merge, publish,
 * distribute, sublicense, and/or sell copies of the Software, and to
 * permit persons to whom the Software is furnished to do so, subject to
 * the following conditions:
 *
 * The above copyright notice and this permission notice shall be
 * included in all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND,
 * EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF
 * MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
 * NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE
 * LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION
 * OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package io.github.astrapi69.mutation.ratchet.gradle;

import io.github.astrapi69.mutation.ratchet.Strictness;

/**
 * The strictness by the name a build script writes, {@code strictness = 'lenient'}, for the
 * extension and for the tasks alike. With a setter that takes the name, Gradle does not turn the
 * String into the enum itself, which it deprecates since Gradle 8 and will refuse in Gradle 10
 */
final class StrictnessName
{

	/** Holds only the one function */
	private StrictnessName()
	{
	}

	/**
	 * The strictness of the given name; the case of the name does not matter
	 *
	 * @param name
	 *            {@code strict} or {@code lenient}, or {@code null}
	 * @return the strictness of that name, or {@code null} for {@code null}, which removes a value
	 *         set before
	 * @throws IllegalArgumentException
	 *             if the name is neither
	 */
	static Strictness of(String name)
	{
		if (name == null)
		{
			return null;
		}
		for (Strictness candidate : Strictness.values())
		{
			if (candidate.name().equalsIgnoreCase(name))
			{
				return candidate;
			}
		}
		throw new IllegalArgumentException(
			"strictness must be strict or lenient, not '" + name + "'");
	}
}
