package dev.formz.core.content;

/**
 * One data-driven thing that happens when content is used. Packs can only choose from this fixed
 * list, so a pack can never run commands or code.
 *
 * @param value the message text, or the sound or effect ID
 * @param amount health for HEAL, volume for SOUND, duration in ticks for EFFECT
 * @param extra pitch for SOUND, amplifier for EFFECT
 */
public record Action(Type type, String value, double amount, double extra) {
    public enum Type { MESSAGE, SOUND, EFFECT, HEAL }
}
