import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

public class TictactoeServer {
    private static final int PORT = 2459;
    private static final Queue<ClientHandler> waitingPlayers = new ConcurrentLinkedQueue<>();
    private static final Map<String, GameRoom> activeGames = new ConcurrentHashMap<>();
    
    public static void main(String[] args) {
        try (ServerSocket serverSocket = new ServerSocket(PORT)) {
            System.out.println("TicTacToe Server started on port " + PORT);
            
            while (true) {
                Socket clientSocket = serverSocket.accept();
                System.out.println("New client connected: " + clientSocket.getInetAddress());
                
                // Handle each client in a separate thread
                ClientHandler clientHandler = new ClientHandler(clientSocket);
                new Thread(clientHandler).start();
            }
        } catch (IOException e) {
            System.err.println("Server error: " + e.getMessage());
        }
    }
    
    public static synchronized int getQueuePosition(ClientHandler player) {
        int position = 0;
        for (ClientHandler waitingPlayer : waitingPlayers) {
            if (waitingPlayer == player) {
                return position;
            }
            position++;
        }
        return -1; // Not in queue
    }

    // Matchmaking: pair waiting players
    public static synchronized boolean tryMatchmaking(ClientHandler player) {
        if (waitingPlayers.isEmpty()) {
            waitingPlayers.offer(player);
            player.setPlayerSymbol("X"); // First player gets X
            System.out.println("Player " + player.getPlayerId() + " added to matchmaking queue as X. Queue size: " + waitingPlayers.size());
            return false;
        } else {
            ClientHandler opponent = waitingPlayers.poll();
            if (opponent != null && opponent.isConnected()) {
                // First player (already waiting) is X, new player is O
                player.setPlayerSymbol("O");
                opponent.setPlayerSymbol("X"); // Ensure opponent knows they're X
                
                // Create a new game room
                GameRoom game = new GameRoom(opponent, player);
                activeGames.put(opponent.getPlayerId(), game);
                activeGames.put(player.getPlayerId(), game);
                
                System.out.println("Match found! Created game between " + 
                    opponent.getPlayerId() + " (X) and " + player.getPlayerId() + " (O)");
                return true;
            } else {
                // If opponent disconnected, add current player back to queue as X
                waitingPlayers.offer(player);
                player.setPlayerSymbol("X");
                return false;
            }
        }
    }
    
    public static void removeFromMatchmaking(ClientHandler player) {
        waitingPlayers.remove(player);
    }
    
    public static void removeGame(String playerId) {
        GameRoom game = activeGames.get(playerId);
        if (game != null) {
            // Remove this player from the game tracking
            activeGames.remove(playerId);
            
            // Only notify about disconnection if the game is still active
            // The GameRoom will handle cleaning up the other player
            game.notifyPlayerDisconnected(playerId);
            
            System.out.println("Removed game for player: " + playerId);
        }
    }
}

class GameRoom {
    private ClientHandler playerX;
    private ClientHandler playerO;
    private char[][] grid;
    private boolean isPlayerXTurn;
    private boolean gameFinished;
    private String gameId;
    
    public GameRoom(ClientHandler playerX, ClientHandler playerO) {
        this.playerX = playerX;
        this.playerO = playerO;
        this.grid = new char[3][3];
        this.isPlayerXTurn = true;
        this.gameFinished = false;
        this.gameId = UUID.randomUUID().toString().substring(0, 8);
        
        initializeGrid();
        setupPlayers();
        startGame();
    }
    
    // Initialize the grid with empty spaces
    private void initializeGrid() {
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                grid[i][j] = ' ';
            }
        }
    }
    
    public synchronized String getCurrentGrid() {
    String gridResponse = gridToString();
    String gameStatus = checkGameStatus();
    
    if (!gameStatus.isEmpty()) {
        // Append status as the fourth line
        gridResponse += gameStatus + "\r\n";
    }
    
    return gridResponse;
}

    private void setupPlayers() {
    playerX.setGameRoom(this);
    playerX.setPlayerTurn(true);
    
    playerO.setGameRoom(this);
    playerO.setPlayerTurn(false);
}
    
    private void startGame() {
    System.out.println("Starting game " + gameId + ": " + 
        playerX.getPlayerId() + " (X) vs " + playerO.getPlayerId() + " (O)");
    }
    
    public boolean makeMove(ClientHandler player, int row, int col) {
    synchronized (this) {
        if (gameFinished) {
            player.sendResponse("GAME FINISHED");
            return false;
        }
        
        // Check if it's player's turn
        boolean isXTurn = isPlayerXTurn;
        boolean playerIsX = (player == playerX);
        
        if ((isXTurn && !playerIsX) || (!isXTurn && playerIsX)) {
            player.sendResponse("NOT YOUR TURN");
            return false;
        }
        
        // Check if cell is occupied
        if (grid[row][col] != ' ') {
            player.sendResponse("CELL OCCUPIED");
            return false;
        }
        
        // Place the symbol
        char symbol = isPlayerXTurn ? 'X' : 'O';
        grid[row][col] = symbol;
        
        // Check game status
        String gameStatus = checkGameStatus();
        
        // Switch turns or end game
        if (gameStatus.isEmpty()) {
            isPlayerXTurn = !isPlayerXTurn;
        } else {
            gameFinished = true;
        }
        
        // ONLY send response to the player who made the move
        // Other player must use UPDATE to see the change
        String gridResponse = gridToString();
        if (!gameStatus.isEmpty()) {
            gridResponse += gameStatus + "\r\n";
        }
        
        player.sendGrid(gridResponse);
        
        return true;
    }
}
    
    public synchronized String checkGameStatus() {
    // Check rows
    for (int i = 0; i < 3; i++) {
        if (grid[i][0] != ' ' && grid[i][0] == grid[i][1] && grid[i][1] == grid[i][2]) {
            return grid[i][0] + " WON";
        }
    }
    
    // Check columns
    for (int j = 0; j < 3; j++) {
        if (grid[0][j] != ' ' && grid[0][j] == grid[1][j] && grid[1][j] == grid[2][j]) {
            return grid[0][j] + " WON";
        }
    }
    
    // Check diagonals
    if (grid[0][0] != ' ' && grid[0][0] == grid[1][1] && grid[1][1] == grid[2][2]) {
        return grid[0][0] + " WON";
    }
    if (grid[0][2] != ' ' && grid[0][2] == grid[1][1] && grid[1][1] == grid[2][0]) {
        return grid[0][2] + " WON";
    }
    
    // Check for draw
    boolean isFull = true;
    for (int i = 0; i < 3; i++) {
        for (int j = 0; j < 3; j++) {
            if (grid[i][j] == ' ') {
                isFull = false;
                break;
            }
        }
        if (!isFull) break;
    }
    
    if (isFull) {
        return "DRAW";
    }
    
    return "";  // Game still ongoing
}
    
    private String gridToString() {
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < 3; i++) {
        for (int j = 0; j < 3; j++) {
            sb.append(grid[i][j] == ' ' ? ' ' : grid[i][j]);
            if (j < 2) {
                sb.append(" ");
            }
        }
        sb.append("\r\n");
    }
    return sb.toString();
}
    
    public void notifyPlayerDisconnected(String playerId) {
        System.out.println("Player disconnected from game " + gameId + ": " + playerId);
        
        ClientHandler localPlayerX = this.playerX;
        ClientHandler localPlayerO = this.playerO;
        
        ClientHandler remainingPlayer = null;
        
        if (localPlayerX != null && localPlayerX.getPlayerId().equals(playerId)) {
            remainingPlayer = localPlayerO;
        } else if (localPlayerO != null && localPlayerO.getPlayerId().equals(playerId)) {
            remainingPlayer = localPlayerX;
        }
        
        // Notify the remaining player if they're still connected
        if (remainingPlayer != null && remainingPlayer.isConnected()) {
            // Send grid with OPPONENT QUIT status as fourth line
            String finalGrid = gridToString() + "OPPONENT QUIT\r\n";
            remainingPlayer.sendGrid(finalGrid);
            
            // Mark game as finished
            this.gameFinished = true;
            remainingPlayer.setGameRoom(null);
        }
        
        // Clean up references
        if (localPlayerX != null && localPlayerX.getPlayerId().equals(playerId)) {
            this.playerX = null;
        }
        if (localPlayerO != null && localPlayerO.getPlayerId().equals(playerId)) {
            this.playerO = null;
        }
        
        this.gameFinished = true;
    }
    
    public String getOtherPlayerId(String playerId) {
        if (playerX != null && playerX.getPlayerId().equals(playerId)) {
            return (playerO != null) ? playerO.getPlayerId() : null;
        } else if (playerO != null && playerO.getPlayerId().equals(playerId)) {
            return (playerX != null) ? playerX.getPlayerId() : null;
        }
        return null;
    }
    
    public String getGameId() {
        return gameId;
    }
}

class ClientHandler implements Runnable {
    private Socket socket;
    private BufferedReader in;
    private PrintWriter out;
    private String gameMode;
    private String playerSymbol;
    private char[][] grid;
    private boolean gameStarted;
    private boolean isPlayerTurn;
    private GameRoom gameRoom;
    private String playerId;
    
    public ClientHandler(Socket socket) {
        this.socket = socket;
        this.grid = new char[3][3];
        this.playerId = UUID.randomUUID().toString().substring(0, 8);
        initializeGrid();
        this.gameStarted = false;
        this.isPlayerTurn = false;
    }

    public String getPlayerId() {
        return playerId;
    }
    
    public boolean isConnected() {
        return socket != null && !socket.isClosed() && socket.isConnected();
    }
    
    public void setGameRoom(GameRoom gameRoom) {
        this.gameRoom = gameRoom;
    }
    
    public void setPlayerSymbol(String symbol) {
        this.playerSymbol = symbol;
    }
    
    public void setPlayerTurn(boolean isTurn) {
        this.isPlayerTurn = isTurn;
    }
    
    public String getPlayerSymbol() {
        return playerSymbol;
    }
    
    private void initializeGrid() {
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                grid[i][j] = ' ';
            }
        }
    }
    
    @Override
    public void run() {
        try {
            // Set timeout to prevent hanging connections
            socket.setSoTimeout(60000);
            
            in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
            out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), "UTF-8"), true);
            
            // Process client requests
            String request;
            while ((request = readRequest()) != null) {
                System.out.println("Received from " + playerId + ": " + request);
                processRequest(request);
                
                // If client sent QUIT, break the loop
                if (request.equals("QUIT")) {
                    break;
                }
            }
        } catch (SocketTimeoutException e) {
            System.out.println("Client timeout: " + socket.getInetAddress());
        } catch (IOException e) {
            System.err.println("Client handler error: " + e.getMessage());
        } finally {
            closeConnection();
        }
    }
    
    private String readRequest() throws IOException {
        StringBuilder request = new StringBuilder();
        String line;
        
        try {
            while ((line = in.readLine()) != null) {
                if (line.isEmpty()) {
                    // Empty line indicates end of request
                    break;
                }
                if (request.length() > 0) {
                    request.append(" ");
                }
                request.append(line.trim());
            }
        } catch (SocketTimeoutException e) {
            return null;
        }
        
        return request.length() > 0 ? request.toString() : null;
    }
    
    private void processRequest(String request) {
        if (request == null || request.trim().isEmpty()) {
            sendResponse("WRONG");
            return;
        }
        
        request = request.trim().toUpperCase();
        
        if (request.matches("^START BOT [XO]$")) {
            String symbol = request.substring(10);
            handleStartBot(symbol);
        }
        else if (request.equals("START PLAYER")) {
            handleStartPlayer();
        }
        else if (request.matches("^PUT [0-2] [0-2]$")) {
            String[] parts = request.split(" ");
            int row = Integer.parseInt(parts[1]);
            int col = Integer.parseInt(parts[2]);
            handlePut(row, col);
        }
        else if (request.equals("UPDATE")) {
            handleUpdate();
        }
        else if (request.equals("QUIT")) {
            // Connection will be closed in the main loop
        }
        else if (request.startsWith("PUT")) {
            String[] parts = request.split(" ");
            if (parts.length != 3) {
                sendResponse("WRONG");
            } else {
                try {
                    int row = Integer.parseInt(parts[1]);
                    int col = Integer.parseInt(parts[2]);
                    if (row < 0 || row > 2 || col < 0 || col > 2) {
                        sendResponse("INVALID RANGE");
                    }
                } catch (NumberFormatException e) {
                    sendResponse("WRONG");
                }
            }
        }
        else if (request.startsWith("START BOT")) {
            String[] parts = request.split(" ");
            if (parts.length != 3 || !parts[2].matches("[XO]")) {
                sendResponse("WRONG");
            }
        }
        else {
            sendResponse("WRONG");
        }
    }
    
    private void handleStartBot(String symbol) {
        // Remove from matchmaking if was waiting
        TictactoeServer.removeFromMatchmaking(this);
        
        gameMode = "BOT";
        playerSymbol = symbol;
        gameStarted = true;
        initializeGrid();
        
        String gridResponse = gridToString();
        if (playerSymbol.equals("O")) {
            // Bot plays first
            makeBotMove();
            gridResponse = gridToString();
        }
        
        sendGrid(gridResponse);
    }
        
    private void handleStartPlayer() {
        gameMode = "PLAYER";
        gameStarted = true;
        
        // Try to find an opponent through matchmaking
        boolean matched = TictactoeServer.tryMatchmaking(this);
        
        // Immediately send player assignment - don't wait for opponent
        if (!matched) {
            // First player - gets X and waits
            sendResponse("PLAYER X");
        } else {
            // Second player - gets O and game starts immediately  
            sendResponse("PLAYER O");
        }
    }

    private void handlePut(int row, int col) {
        if (!gameStarted) {
            sendResponse("NO GAME MODE");
            return;
        }
        
        if (gameMode.equals("BOT")) {
            // Check if bot game is finished
            if (checkGameStatus().length() > 0) {
                sendResponse("GAME FINISHED");
                return;
            }
            handleBotGamePut(row, col);
        } else if (gameMode.equals("PLAYER") && gameRoom != null) {
            // Multiplayer game - delegate to game room
            gameRoom.makeMove(this, row, col);
        } else {
            sendResponse("NO GAME MODE");
        }
    }
    
    private void handleBotGamePut(int row, int col) {
        // Check if game is already finished
        String currentStatus = checkGameStatus();
        if (currentStatus.length() > 0) {
            sendResponse("GAME FINISHED");
            return;
        }
        
        // Check if cell is occupied
        if (grid[row][col] != ' ') {
            sendResponse("CELL OCCUPIED");
            return;
        }
        
        // Place player's symbol
        grid[row][col] = playerSymbol.charAt(0);
        
        // Check game status
        String gameStatus = checkGameStatus();
        
        // If single player mode and game not over, bot plays
        if (gameMode.equals("BOT") && gameStatus.equals("")) {
            makeBotMove();
            gameStatus = checkGameStatus();
        }
        
        String gridResponse = gridToString();
        if (!gameStatus.equals("")) {
            gridResponse += gameStatus + "\r\n";
        }
        
        sendGrid(gridResponse);
    }
    
    private void handleUpdate() {
        if (!gameStarted) {
            sendResponse("NO GAME MODE");
            return;
        }
        
        if (gameMode.equals("BOT")) {
            String gameStatus = checkGameStatus();
            String gridResponse = gridToString();
            if (!gameStatus.equals("")) {
                gridResponse += gameStatus + "\r\n";
            }
            sendGrid(gridResponse);
        } else if (gameMode.equals("PLAYER")) {
            if (gameRoom != null) {
                // Multiplayer game - get current grid from game room
                String gridResponse = gameRoom.getCurrentGrid();
                sendGrid(gridResponse);
            } else {
                // Still waiting for opponent
                sendResponse("NO GAME MODE");
            }
        }
    }
    
    private void makeBotMove() {
        Random random = new Random();
        char botSymbol = (playerSymbol.equals("X")) ? 'O' : 'X';
        
        // Find empty cells
        List<int[]> emptyCells = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                if (grid[i][j] == ' ') {
                    emptyCells.add(new int[]{i, j});
                }
            }
        }
        
        // Place bot symbol in random empty cell
        if (!emptyCells.isEmpty()) {
            int[] cell = emptyCells.get(random.nextInt(emptyCells.size()));
            grid[cell[0]][cell[1]] = botSymbol;
        }
    }
    
    private String checkGameStatus() {
        // Check rows
        for (int i = 0; i < 3; i++) {
            if (grid[i][0] != ' ' && grid[i][0] == grid[i][1] && grid[i][1] == grid[i][2]) {
                return grid[i][0] + " WON";
            }
        }
        
        // Check columns
        for (int j = 0; j < 3; j++) {
            if (grid[0][j] != ' ' && grid[0][j] == grid[1][j] && grid[1][j] == grid[2][j]) {
                return grid[0][j] + " WON";
            }
        }
        
        // Check diagonals
        if (grid[0][0] != ' ' && grid[0][0] == grid[1][1] && grid[1][1] == grid[2][2]) {
            return grid[0][0] + " WON";
        }
        if (grid[0][2] != ' ' && grid[0][2] == grid[1][1] && grid[1][1] == grid[2][0]) {
            return grid[0][2] + " WON";
        }
        
        // Check for draw
        boolean isFull = true;
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                if (grid[i][j] == ' ') {
                    isFull = false;
                    break;
                }
            }
            if (!isFull) break;
        }
        
        if (isFull) {
            return "DRAW";
        }
        
        return "";  // Game still ongoing
    }
    
    private String gridToString() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                sb.append(grid[i][j]);
                if (j < 2) {
                    sb.append(" ");
                }
            }
            sb.append("\r\n");
        }
        return sb.toString();
    }
    
    public void sendResponse(String response) {
        if (out != null) {
            out.print(response + "\r\n");
            out.print("\r\n");
            out.flush();
        }
    }
    
    public void sendGrid(String grid) {
        if (out != null) {
            out.print(grid);
            out.print("\r\n");
            out.flush();
        }
    }
    
    private void closeConnection() {
        try {
            // Clean up matchmaking and game state FIRST
            TictactoeServer.removeFromMatchmaking(this);
            
            // Only remove from games if we have a playerId
            if (playerId != null) {
                TictactoeServer.removeGame(playerId);
            }
            
            // Close the streams and socket only when explicitly called
            // (not automatically when game finishes)
            if (in != null) {
                in.close();
            }
            if (out != null) {
                out.close();
            }
            if (socket != null) {
                socket.close();
                System.out.println("Client disconnected: " + socket.getInetAddress());
            }
        } catch (IOException e) {
            System.err.println("Error closing connection: " + e.getMessage());
        } finally {
            // Ensure all references are cleared
            in = null;
            out = null;
            socket = null;
            gameRoom = null;
        }
    }
}