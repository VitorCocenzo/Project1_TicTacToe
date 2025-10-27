import java.io.*;
import java.net.*;
import java.util.*;

public class TictactoeClient {
    private Socket socket;
    private BufferedReader in;
    private PrintWriter out;
    private Scanner scanner;
    
    public static void main(String[] args) {
        TictactoeClient client = new TictactoeClient();
        client.start();
    }
    
public void start() {
    scanner = new Scanner(System.in);
    
    try {
        String host = "localhost";
        int port = 2459;
        
        System.out.println("Attempting to connect to " + host + ":" + port + "...");
        
        socket = new Socket(host, port);
        in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
        out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), "UTF-8"), true);
        
        System.out.println("Connected to TicTacToe server!");
        
        // If showMenu returns false, don't proceed to playGame
        if (showMenu()) {
            playGame();
        }
        
    } catch (ConnectException e) {
        System.err.println(" Cannot connect to server! Please make sure:");
        System.err.println("   - The server is running");
        System.err.println("   - Port " + 2459 + " is correct");
    } catch (IOException e) {
        System.err.println(" Connection error: " + e.getMessage());
    } finally {
        closeConnection();
    }
}
    
private boolean showMenu() {
    System.out.println("+-----------Welcome to TicTacToe-----------+");
    System.out.println("              Select your game mode");
    System.out.println("1. Single-player (Bot)");
    System.out.println("2. Multiplayer (Online)");
    System.out.println("+------------------------------------------+");
    
    boolean validChoice = false;
    String protocolCommand = "";
    
    while (!validChoice) {
        String choice = getGameMode();
        
        if (choice.equals("1") || choice.equals("single") || choice.equals("singleplayer")) {
            String symbol = getPlayerSymbol();
            protocolCommand = "START BOT " + symbol;
            validChoice = true;
        } else if (choice.equals("2") || choice.equals("multi") || choice.equals("multiplayer")) {
            protocolCommand = "START PLAYER";
            validChoice = true;
        } else {
            System.out.println("Please try again with 1, 2, single, multi, ...");
        }
    }
    
    // Send the command to server
    sendRequest(protocolCommand);
    
    // Read and process server response
    try {
        // In showMenu() method, after sending START PLAYER:
        String response = readResponse();
        if (response != null) {
            // Handle PLAYER assignment in multiplayer
            if (response.matches("PLAYER\\s+.*")) {
                System.out.println("You are player: " + response.substring(7));
                return true;
            }
            
            // Process any other response
            processServerResponse(response);
            
            if (!response.matches("WRONG\\s*") && !response.matches("NO GAME MODE\\s*")) {
                return true;
            } else {
                System.out.println("Failed to start game. Please try again.");
                return showMenu(); // Retry
            }
        } else {
            handleConnectionLost("No response from server after menu selection.");
            return false;
        }
    } catch (SocketException e) {
        handleConnectionLost("Connection lost during menu setup: " + e.getMessage());
        return false;
    } catch (IOException e) {
        System.err.println("Error reading server response: " + e.getMessage());
        return false;
    } catch (NoSuchElementException | IllegalStateException e) {
        System.out.println("\nGame session terminated by user.");
        return false;
    }
}

private String getGameMode() {
    System.out.print("Enter your choice: ");
    String choice = scanner.nextLine().trim().toLowerCase();
    
    // Simple mapping without validation - server will validate
    if (choice.equals("1") || choice.equals("single") || choice.equals("singleplayer")) {
        return "1";
    } else if (choice.equals("2") || choice.equals("multi") || choice.equals("multiplayer")) {
        return "2";
    }
    return choice; // Let server handle invalid choices
}

private String getPlayerSymbol() {
    System.out.println("\nSymbol choices:");
    System.out.println("X - Play first (you start the game)");
    System.out.println("O - Play second (bot starts the game)");
    System.out.print("Choose your symbol (X or O): ");
    
    return scanner.nextLine().trim().toUpperCase(); // Normalize the input
}

private void playGame() {
    boolean gameFinished = false;
    boolean waitingForOpponent = false;
    
    // For multiplayer, determine if it's Player X (waiting) or Player O (immediate play)
    sendRequest("UPDATE");  // Send an UPDATE to check our current status
    
    try {
        String initialResponse = readResponse();
        if (initialResponse != null) {
            processServerResponse(initialResponse);
            
            // If get "NO GAME MODE", Player X is waiting for opponent
            // If get a grid or player assignment, it is Player O and game is ready
            if (initialResponse.matches("NO GAME MODE\\s*")) {
                waitingForOpponent = true;
            } else if (isGridResponse(initialResponse) || initialResponse.matches("PLAYER\\s+.*")) {
                waitingForOpponent = false;     // Player O - game is ready to play

            }
        }
    } catch (IOException e) {
        System.err.println("Error reading initial status: " + e.getMessage());
    }
    
    while (true) {
        if (socket.isClosed() || !socket.isConnected()) {
            handleConnectionLost("Connection was closed.");
            break;
        }
        
        try {
            if (waitingForOpponent) {
                // Only Player X sees this - waiting for opponent
                System.out.println("\nWaiting for an opponent... (Enter UPDATE to check status, QUIT to exit)");
                String input = scanner.nextLine().trim();
                
                if (input.equalsIgnoreCase("QUIT")) {
                    sendRequest("QUIT");
                    break;
                } else if (input.equalsIgnoreCase("UPDATE")) {
                    sendRequest("UPDATE");
                    
                    // Read server response
                    String response = readResponse();
                    if (response != null) {
                        processServerResponse(response);
                        
                        // Check if opponent joined (received a grid response)
                        if (!response.matches("NO GAME MODE\\s*")) {
                            waitingForOpponent = false; // Game started!
                            System.out.println("Opponent found! Game starting...");
                        }
                        // Otherwise ("NO GAME MODE"), keep waiting
                    } else {
                        handleConnectionLost("Server closed the connection.");
                        break;
                    }
                } else {
                    System.out.println("Only UPDATE or QUIT commands are allowed while waiting.");
                }
            } else if (!gameFinished) {
                // Normal gameplay for both players
                System.out.println("Enter your move (row col), UPDATE to refresh, or QUIT to exit:");
                String input = scanner.nextLine().trim();
                
                if (input.equalsIgnoreCase("QUIT")) {
                    sendRequest("QUIT");
                    break;
                } else if (input.equalsIgnoreCase("UPDATE")) {
                    sendRequest("UPDATE");
                } else {
                    String[] coordinates = input.split("\\s+");
                    if (coordinates.length == 2) {
                        sendRequest("PUT " + coordinates[0] + " " + coordinates[1]);
                    } else {
                        System.out.println("\nInvalid format. Use: row col (e.g., '1 1')");
                        continue;
                    }
                }
                
                // Read and process server response
                String response = readResponse();
                if (response != null) {
                    processServerResponse(response);
                    
                    // Check if game ended
                    if (response.contains("WON") || response.contains("DRAW") || response.contains("OPPONENT QUIT")) {
                        gameFinished = true;
                        System.out.println("Game finished! You can use UPDATE to view the final grid or QUIT to exit.");
                    }
                } else {
                    handleConnectionLost("Server closed the connection.");
                    break;
                }
            } else {
                // Game finished state
                System.out.print("\nEnter UPDATE or QUIT: ");
                String input = scanner.nextLine().trim();
                
                if (input.equalsIgnoreCase("QUIT")) {
                    sendRequest("QUIT");
                    break;
                } else if (input.equalsIgnoreCase("UPDATE")) {
                    sendRequest("UPDATE");
                } else {
                    // Check if this looks like a move command (two numbers)
                    String[] coordinates = input.split("\\s+");
                    if (coordinates.length == 2) {
                        try {
                            int row = Integer.parseInt(coordinates[0]);
                            int col = Integer.parseInt(coordinates[1]);
                            // If both are numbers, format as proper PUT request
                            sendRequest("PUT " + row + " " + col);
                        } catch (NumberFormatException e) {
                            // If not numbers, send as-is (will get WRONG from server)
                            sendRequest(input);
                        }
                    } else {
                        // Not a move format, send as-is
                        sendRequest(input);
                    }
                }
                
                // Read and process server response
                String response = readResponse();
                if (response != null) {
                    processServerResponse(response);
                } else {
                    handleConnectionLost("Server closed the connection.");
                    break;
                }
            }
        } catch (SocketException e) {
            handleConnectionLost(e.getMessage());
            break;
        } catch (IOException e) {
            System.err.println("Error reading server response: " + e.getMessage());
            break;
        } catch (NoSuchElementException | IllegalStateException e) {
            System.out.println("\nGame session terminated by user.");
            break;
        }
    }
}

    // Helper method to check if response contains a grid
    private boolean isGridResponse(String response) {
        if (response == null) return false;
        
        // Simple check: if response has multiple lines and contains X or O symbols, it's likely a grid
        String[] lines = response.split("\\r?\\n");
        if (lines.length >= 3) {
            for (String line : lines) {
                if (line.contains("X") || line.contains("O")) {
                    return true;
                }
            }
        }
        return false;
    }

    private void processServerResponse(String response) {
        if (response == null) return;
        
        // Handle specific server responses
        if (response.matches("(?s).*WRONG.*")) {
            System.out.println("\nInvalid command sent to server.");
        } else if (response.matches("(?s).*CELL OCCUPIED.*")) {
            System.out.println("\nThat cell is already occupied!");
        } else if (response.matches("(?s).*INVALID RANGE.*")) {
            System.out.println("\nInvalid coordinates! Row and column must be 0, 1, or 2.");
        } else if (response.matches("(?s).*NOT YOUR TURN.*")) {
            System.out.println("\nWait for your turn!");
        } else if (response.matches("(?s).*GAME FINISHED.*")) {
            System.out.println("\nThe game has already finished! Use UPDATE to view the final grid or QUIT to exit.");
        } else if (response.matches("(?s).*NO GAME MODE.*")) {
            System.out.println("\nNo game started yet! Please select a game mode first (Or wait for the game to start, if in multiplayer).");
        } else if (response.matches("PLAYER\\s+.*")) {
            System.out.println("\nYou are player: " + response.substring(7));
        } else if (response.matches("(?s).*OPPONENT QUIT.*")) {
            System.out.println("\n" + response);
        } else {
            // For grid responses, display with row/column numbers
            if (isGridResponse(response)) {
                displayGrid(response);
            } else {
                System.out.println("\n" + response);
            }
        }
    }

    private void displayGrid(String response) {
        System.out.println("\nCurrent grid:");
        System.out.println("    0   1   2");
        System.out.println("  +---+---+---+");

        char[][] grid = parseSimpleGrid(response);

        for (int i = 0; i < 3; i++) {
            System.out.print(i + " | ");
            for (int j = 0; j < 3; j++) {
                System.out.print(grid[i][j] + " | ");
            }
            System.out.println();
            if (i < 2) {
                System.out.println("  +---+---+---+");
            }
        }

        // Show status if thre is a game result
        if (response != null && (response.contains("WON") || response.contains("DRAW"))) {
            System.out.println("\nGame result: " + extractGameStatus(response));
        }
    }

    private char[][] parseSimpleGrid(String response) {
        char[][] grid = {
            {' ', ' ', ' '},
            {' ', ' ', ' '},
            {' ', ' ', ' '}
        };

        if (response == null || response.isEmpty()) return grid;

        String[] lines = response.split("\\r?\\n");
        int gridLinesFound = 0;

        for (String line : lines) {
            if (line == null || line.isEmpty()) continue;
            
            if (gridLinesFound >= 3) break;

            if (line.length() < 5) continue;

            char a = line.charAt(0);
            char b = line.charAt(2);
            char c = line.charAt(4);
            if (isValid(a) && isValid(b) && isValid(c)) {
                grid[gridLinesFound][0] = (a == ' ') ? ' ' : a;
                grid[gridLinesFound][1] = (b == ' ') ? ' ' : b;
                grid[gridLinesFound][2] = (c == ' ') ? ' ' : c;
                gridLinesFound++;
            }
        }

        return grid;
    }

    private boolean isValid(char ch) {
        return ch == 'X' || ch == 'O' || ch == ' ';
    }
    
    private void sendRequest(String request) {
        out.print(request + "\r\n");
        out.print("\r\n");
        out.flush();
        System.out.println("Sent: " + request);
    }
    
    private String readResponse() throws IOException {
        StringBuilder response = new StringBuilder();
        String line;
        
        // Read the first line of the response
        line = in.readLine();
        if (line == null) {
            return null; // Connection closed
        }
        
        // Check if this is a single-line response (like WRONG, CELL OCCUPIED, etc.)
        if (isSingleLineResponse(line)) {
            return line;
        }
        
        // For multi-line responses (grid), read until empty line
        response.append(line).append("\n");
        while ((line = in.readLine()) != null) {
            if (line.isEmpty()) {
                break; // Empty line indicates end of response
            }
            response.append(line).append("\n");
        }
        
        return response.toString();
    }

    private boolean isSingleLineResponse(String line) {
        if (line == null) return true;
        String t = line.trim();
        // common single line responses from server
        return t.matches("(?s).*WRONG.*") || t.matches("CELL OCCUPIED\\s*") || t.matches("OPPONENT QUIT.*") || t.equals("START BOT")
        || t.equals("START BOT X") || t.equals("START BOT O") || t.equals("X WON") || t.equals("O WON") || t.equals("DRAW");
    }

    private String extractGameStatus(String response) {
        if (response == null) return "";
        
        String[] lines = response.split("\\r?\\n");
        for (String line : lines) {
            if (line.contains("WON") || line.contains("DRAW")) {
                return line.trim();
            }
        }
        return "";
    }


    private void handleConnectionLost(String reason) {
    System.out.println("\n  Connection to server lost!");
    System.out.println("Possible reasons:");
    System.out.println("- Server was closed or crashed");
    System.out.println("- Connection timed out (inactivity for 30+ seconds)");
    System.out.println("- Network issues");
    System.out.println("Please restart the client to play again.");
    
    // Make sure to close the connection properly
    closeConnection();
    }
    
    private void closeConnection() {
        try {
            if (in != null) in.close();
            if (out != null) out.close();
            if (socket != null) socket.close();
            if (scanner != null) scanner.close();
            System.out.println("Disconnected from server.");
        } catch (IOException e) {
            System.err.println("Error closing connection: " + e.getMessage());
        }
    }
}