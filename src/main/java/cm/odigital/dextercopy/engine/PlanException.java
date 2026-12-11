package cm.odigital.dextercopy.engine;

/**
 * Raised when the selected sources and destination do not make a valid job
 * (missing source, destination inside the source, and so on).
 *
 * <p>The message is written for humans and is shown verbatim in the UI.</p>
 */
public class PlanException extends Exception {

    private static final long serialVersionUID = 1L;

    public PlanException(String message) {
        super(message);
    }

    public PlanException(String message, Throwable cause) {
        super(message, cause);
    }
}
