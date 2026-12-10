package sonar.fluxnetworks.common.connection;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import sonar.fluxnetworks.api.FluxConstants;
import sonar.fluxnetworks.api.network.AccessLevel;
import sonar.fluxnetworks.api.network.SecurityLevel;
import sonar.fluxnetworks.common.device.energy.UltimateEnergyStorage;

import javax.annotation.Nonnull;
import java.math.BigInteger;
import java.util.UUID;

public final class PersonalFluxNetwork {

    private final UUID mOwnerUUID;
    private final UltimateEnergyStorage mEnergyStorage = new UltimateEnergyStorage();
    private SecurityLevel mSecurityLevel = SecurityLevel.PRIVATE;
    private BigInteger mTotalInput = BigInteger.ZERO;
    private BigInteger mTotalOutput = BigInteger.ZERO;
    private BigInteger mLastTickInput = BigInteger.ZERO;
    private BigInteger mLastTickOutput = BigInteger.ZERO;
    private int mEnergyType;
    private boolean mDisableLimit;

    public PersonalFluxNetwork(UUID owner) {
        mOwnerUUID = owner;
    }

    public void onEndServerTick() {
        mTotalInput = mTotalInput.add(mLastTickInput);
        mTotalOutput = mTotalOutput.add(mLastTickOutput);
        mLastTickInput = BigInteger.ZERO;
        mLastTickOutput = BigInteger.ZERO;
    }

    public void addEnergyInput(BigInteger amount) {
        if (amount.signum() <= 0) return;
        mEnergyStorage.addEnergy(amount);
        mLastTickInput = mLastTickInput.add(amount);
    }

    public BigInteger addEnergyOutput(BigInteger requested) {
        BigInteger removed = mEnergyStorage.removeEnergy(requested);
        mLastTickOutput = mLastTickOutput.add(removed);
        return removed;
    }

    public void addEnergy(BigInteger amount) { addEnergyInput(amount); }
    public BigInteger removeEnergy(BigInteger amount) { return addEnergyOutput(amount); }
    public BigInteger getStoredEnergy() { return mEnergyStorage.getEnergy(); }
    public UltimateEnergyStorage getEnergyStorage() { return mEnergyStorage; }
    public String getNetworkName() { return "Personal Network"; }
    public int getNetworkColor() { return FluxConstants.INVALID_NETWORK_COLOR; }
    public UUID getOwnerUUID() { return mOwnerUUID; }
    public BigInteger getTotalInput() { return mTotalInput; }
    public BigInteger getTotalOutput() { return mTotalOutput; }
    public BigInteger getLastTickInput() { return mLastTickInput; }
    public BigInteger getLastTickOutput() { return mLastTickOutput; }
    public int getEnergyType() { return mEnergyType; }
    public void setEnergyType(int type) { mEnergyType = Math.max(0, Math.min(8, type)); }
    public boolean isDisableLimit() { return mDisableLimit; }
    public void setDisableLimit(boolean disable) { mDisableLimit = disable; }
    public boolean isValid() { return true; }

    public AccessLevel getPlayerAccess(@Nonnull Player player) {
        if (player.getUUID().equals(mOwnerUUID)) return AccessLevel.OWNER;
        return mSecurityLevel == SecurityLevel.PUBLIC ? AccessLevel.USER : AccessLevel.BLOCKED;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("owner", mOwnerUUID);
        tag.putString("security", mSecurityLevel.name());
        tag.putInt("energy_type", mEnergyType);
        tag.putBoolean("disable_limit", mDisableLimit);
        tag.putString("total_input", mTotalInput.toString());
        tag.putString("total_output", mTotalOutput.toString());
        mEnergyStorage.writeNBT(tag);
        return tag;
    }

    public static PersonalFluxNetwork load(CompoundTag tag) {
        PersonalFluxNetwork network = new PersonalFluxNetwork(tag.getUUID("owner"));
        try { network.mSecurityLevel = SecurityLevel.valueOf(tag.getString("security")); }
        catch (IllegalArgumentException ignored) { network.mSecurityLevel = SecurityLevel.PRIVATE; }
        network.mEnergyType = Math.max(0, Math.min(8, tag.getInt("energy_type")));
        network.mDisableLimit = tag.getBoolean("disable_limit");
        try { network.mTotalInput = new BigInteger(tag.getString("total_input")).max(BigInteger.ZERO); }
        catch (NumberFormatException ignored) { network.mTotalInput = BigInteger.ZERO; }
        try { network.mTotalOutput = new BigInteger(tag.getString("total_output")).max(BigInteger.ZERO); }
        catch (NumberFormatException ignored) { network.mTotalOutput = BigInteger.ZERO; }
        network.mEnergyStorage.readNBT(tag);
        return network;
    }
}
