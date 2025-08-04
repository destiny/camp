package net.pxies.camp.core

/**
 * TV Remote Command Layout
 * Represents the standard TV remote control commands mapped to string identifiers
 */
enum class TvCommand(val commandName: String, val description: String) {
    // Navigation Commands (Primary TV Navigation)
    UP("up", "Navigate up"),
    DOWN("down", "Navigate down"), 
    LEFT("left", "Navigate left"),
    RIGHT("right", "Navigate right"),
    CONFIRM("confirm", "Confirm selection"),
    BACK("back", "Go back"),
    HOME("home", "Go to home screen"),
    EXIT("exit", "Exit current app"),
    
    // Power & Volume Controls
    POWER("power", "Toggle device power"),
    VOLUME_UP("volup", "Volume up"),
    VOLUME_DOWN("voldown", "Volume down"),
    MUTE("mute", "Toggle mute"),
    
    // Number Pad (0-9)
    NUM_0("0", "Number 0"),
    NUM_1("1", "Number 1"),
    NUM_2("2", "Number 2"),
    NUM_3("3", "Number 3"),
    NUM_4("4", "Number 4"),
    NUM_5("5", "Number 5"),
    NUM_6("6", "Number 6"),
    NUM_7("7", "Number 7"),
    NUM_8("8", "Number 8"),
    NUM_9("9", "Number 9"),
    
    // Color Buttons (Smart TV Features)
    RED("red", "Red button"),
    GREEN("green", "Green button"),
    YELLOW("yellow", "Yellow button"),
    BLUE("blue", "Blue button"),
    
    // App Shortcuts
    NETFLIX("netflix", "Open Netflix"),
    YOUTUBE("youtube", "Open YouTube"),
    
    // Channel Controls
    CHANNEL_UP("chup", "Channel up"),
    CHANNEL_DOWN("chdown", "Channel down");
    
    companion object {
        /**
         * Convert string command to TvCommand enum
         */
        fun fromString(command: String): TvCommand? {
            return values().find { it.commandName.equals(command, ignoreCase = true) }
        }
        
        /**
         * Get all available command names
         */
        fun getAllCommandNames(): List<String> {
            return values().map { it.commandName }
        }
        
        /**
         * Check if a command is valid
         */
        fun isValidCommand(command: String): Boolean {
            return fromString(command) != null
        }
    }
}