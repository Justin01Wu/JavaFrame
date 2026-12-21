package scjp.security;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.KeySpec;

import javax.crypto.Cipher;
import javax.crypto.CipherInputStream;
import javax.crypto.CipherOutputStream;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

public class AESFileEncryption {
	private static final String TRANSFORMATION = "AES/CBC/PKCS5Padding"; // CBC mode with PKCS5Padding
	private static final int IV_LENGTH = 16;

	public static void encryptFile(File inputFile, File outputFile, SecretKey secretKey) throws Exception {
		SecureRandom secureRandom = new SecureRandom();
		byte[] ivBytes = new byte[IV_LENGTH];
		secureRandom.nextBytes(ivBytes);
		IvParameterSpec iv = new IvParameterSpec(ivBytes);

		Cipher cipher = Cipher.getInstance(TRANSFORMATION);
		cipher.init(Cipher.ENCRYPT_MODE, secretKey, iv);

		try (FileInputStream inputStream = new FileInputStream(inputFile);
				FileOutputStream fileOutputStream = new FileOutputStream(outputFile)) {

			// Prefix ciphertext with IV so decryption can reconstruct exact cipher state.
			fileOutputStream.write(ivBytes);

			try (CipherOutputStream outputStream = new CipherOutputStream(fileOutputStream, cipher)) {
				byte[] buffer = new byte[1024];
				int bytesRead;
				while ((bytesRead = inputStream.read(buffer)) != -1) {
					outputStream.write(buffer, 0, bytesRead);
				}
			}
		}
	}

	public static void decryptFile(File inputFile, File outputFile, SecretKey secretKey) throws Exception {
		byte[] ivBytes = new byte[IV_LENGTH];

		try (FileInputStream fileInputStream = new FileInputStream(inputFile)) {
			int ivRead = fileInputStream.read(ivBytes);
			if (ivRead != IV_LENGTH) {
				throw new IllegalArgumentException("Invalid encrypted file: missing IV header.");
			}

			IvParameterSpec iv = new IvParameterSpec(ivBytes);
			Cipher cipher = Cipher.getInstance(TRANSFORMATION);
			cipher.init(Cipher.DECRYPT_MODE, secretKey, iv);

			try (CipherInputStream inputStream = new CipherInputStream(fileInputStream, cipher);
					FileOutputStream outputStream = new FileOutputStream(outputFile)) {
				byte[] buffer = new byte[1024];
				int bytesRead;
				while ((bytesRead = inputStream.read(buffer)) != -1) {
					outputStream.write(buffer, 0, bytesRead);
				}
			}
		}
	}

	public static void zipFolder(File sourceFolder, File outputZip) throws IOException {
		try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(outputZip))) {
			zipFolderRecursive(sourceFolder, sourceFolder.getName(), zos);
		}
	}

	private static void zipFolderRecursive(File file, String entryName, ZipOutputStream zos) throws IOException {
		if (file.isDirectory()) {
			// Add directory entry (trailing slash marks it as a directory)
			zos.putNextEntry(new ZipEntry(entryName + "/"));
			zos.closeEntry();
			File[] children = file.listFiles();
			if (children != null) {
				for (File child : children) {
					zipFolderRecursive(child, entryName + "/" + child.getName(), zos);
				}
			}
		} else {
			zos.putNextEntry(new ZipEntry(entryName));
			try (FileInputStream fis = new FileInputStream(file)) {
				byte[] buffer = new byte[4096];
				int bytesRead;
				while ((bytesRead = fis.read(buffer)) != -1) {
					zos.write(buffer, 0, bytesRead);
				}
			}
			zos.closeEntry();
		}
	}

	public static void unzipFile(File zipFile, File outputDir) throws IOException {
		outputDir.mkdirs();
		try (ZipInputStream zis = new ZipInputStream(new FileInputStream(zipFile))) {
			ZipEntry entry;
			while ((entry = zis.getNextEntry()) != null) {
				File target = new File(outputDir, entry.getName());
				if (entry.isDirectory()) {
					target.mkdirs();
				} else {
					target.getParentFile().mkdirs();
					try (FileOutputStream fos = new FileOutputStream(target)) {
						byte[] buffer = new byte[4096];
						int bytesRead;
						while ((bytesRead = zis.read(buffer)) != -1) {
							fos.write(buffer, 0, bytesRead);
						}
					}
				}
				zis.closeEntry();
			}
		}
	}

	public static void main(String[] args) {

		if (args.length != 3) {
			System.out.println("This program need 3 arguments: E/D/ZE/DZ origPath securityKey");
			System.out.println("  E  : encrypt a file");
			System.out.println("  D  : decrypt a file");
			System.out.println("  ZE : zip a folder then encrypt the zip");
			System.out.println("  DZ : decrypt an encrypted zip then unzip it");
			return;
		}
		try {
			SecretKey secretKey = getKeyFromPassword(args[2], "mySalt123!");
			File originalPath = new File(args[1]);

			if (!originalPath.exists()) {
				System.out.println("Path does not exist: " + originalPath.getAbsolutePath());
				return;
			}
			System.out.println("Path found: " + originalPath.getAbsolutePath());

			if (args[0].equals("E")) {
				File encryptedFile = new File(args[1] + ".enc");
				System.out.println("Encrypting file...");
				encryptFile(originalPath, encryptedFile, secretKey);
				System.out.println("File encrypted successfully: " + encryptedFile.getAbsolutePath());

			} else if (args[0].equals("D")) {
				File decryptedFile = new File(args[1] + ".dec");
				System.out.println("Decrypting file...");
				decryptFile(originalPath, decryptedFile, secretKey);
				System.out.println("File decrypted successfully: " + decryptedFile.getAbsolutePath());

			} else if (args[0].equals("ZE")) {
				if (!originalPath.isDirectory()) {
					System.out.println("ZF operation requires a folder path.");
					return;
				}
				File zipFile = new File(args[1] + ".zip");
				File encryptedFile = new File(args[1] + ".zip.enc");
				System.out.println("Zipping folder...");
				zipFolder(originalPath, zipFile);
				System.out.println("Zip created: " + zipFile.getAbsolutePath());
				System.out.println("Encrypting zip...");
				encryptFile(zipFile, encryptedFile, secretKey);
				zipFile.delete();
				System.out.println("Encrypted zip: " + encryptedFile.getAbsolutePath());

			} else if (args[0].equals("DZ")) {
				File decryptedZip = new File(args[1] + ".dec.zip");
				String outputDirName = args[1].endsWith(".zip.enc")
						? args[1].substring(0, args[1].length() - 8)
						: args[1] + ".extracted";
				File outputDir = new File(outputDirName);
				System.out.println("Decrypting...");
				decryptFile(originalPath, decryptedZip, secretKey);
				System.out.println("Unzipping to: " + outputDir.getAbsolutePath());
				unzipFile(decryptedZip, outputDir);
				decryptedZip.delete();
				System.out.println("Done. Folder restored at: " + outputDir.getAbsolutePath());

			} else {
				System.out.println("Invalid operation. Use E, D, ZF, or DZ.");
			}

		} catch (Exception e) {
			e.printStackTrace();
		}
	}

	public static SecretKey getKeyFromPassword(String password, String salt)
			throws NoSuchAlgorithmException, InvalidKeySpecException {

		SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
		KeySpec spec = new PBEKeySpec(password.toCharArray(), salt.getBytes(), 65536, 256);
		SecretKey secret = new SecretKeySpec(factory.generateSecret(spec).getEncoded(), "AES");
		return secret;
	}

}
