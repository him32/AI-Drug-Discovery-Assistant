package org.example.springai.services;

import org.springframework.stereotype.Service;

import java.io.*;
import java.util.stream.Collectors;

@Service
public class PythonService {

    public String run(String scriptName, String inputJson) {
        try {
            ProcessBuilder pb = new ProcessBuilder("python3", scriptName);

            // OPTIONAL: set working directory if scripts are not in root
            // pb.directory(new File("/path/to/scripts"));

            Process process = pb.start();

            // 🔹 Send input JSON
            try (OutputStream os = process.getOutputStream()) {
                os.write(inputJson.getBytes());
                os.flush();
            }

            // 🔹 Read STDOUT
            BufferedReader stdOut = new BufferedReader(
                    new InputStreamReader(process.getInputStream())
            );

            // 🔹 Read STDERR (MOST IMPORTANT 🔥)
            BufferedReader stdErr = new BufferedReader(
                    new InputStreamReader(process.getErrorStream())
            );

            String output = stdOut.lines().collect(Collectors.joining("\n"));
            String error = stdErr.lines().collect(Collectors.joining("\n"));

            int exitCode = process.waitFor();

            // 🔥 Log everything
            System.out.println("=== PYTHON EXECUTION ===");
            System.out.println("Script: " + scriptName);
            System.out.println("Input: " + inputJson);
            System.out.println("Output: " + output);
            System.out.println("Error: " + error);
            System.out.println("Exit Code: " + exitCode);

            // 🔥 If Python failed → return real error
            if (exitCode != 0) {
                return "PYTHON_ERROR:\n" + error;
            }

            // 🔥 If Python printed error but exitCode=0 (common case)
            if (!error.isEmpty()) {
                return "PYTHON_WARNING:\n" + error + "\nOUTPUT:\n" + output;
            }

            return output;

        } catch (Exception e) {
            return "JAVA_ERROR:\n" + e.getMessage();
        }
    }
}