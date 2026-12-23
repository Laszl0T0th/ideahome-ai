"""Compare resident FP32 matrix multiplication. Data transfer is excluded."""
import statistics
import time
import torch

torch.manual_seed(42)
torch.set_num_threads(8)
print(torch.__version__, torch.version.cuda, torch.cuda.get_device_name())
a, b = torch.randn(2048, 2048), torch.randn(2048, 2048)
for device in ("cpu", "cuda"):
    x, y = a.to(device), b.to(device)
    out = torch.empty_like(x)
    times = []
    for i in range(13):
        t = time.perf_counter()
        torch.mm(x, y, out=out)
        if device == "cuda":
            torch.cuda.synchronize()
        if i >= 3:
            times.append(1000 * (time.perf_counter() - t))
    print(device, "median ms", round(statistics.median(times), 3))
    if device == "cpu":
        ref = out
    else:
        torch.testing.assert_close(out.cpu(), ref, atol=0.001, rtol=0.0001)

# First small neural network: nonlinear XOR task.
net = torch.nn.Sequential(torch.nn.Linear(2, 16), torch.nn.Tanh(), torch.nn.Linear(16, 1)).cuda()
x = torch.tensor([[0.,0.], [0.,1.], [1.,0.], [1.,1.]], device="cuda")
y = torch.tensor([0.,1.,1.,0.], device="cuda")
opt = torch.optim.Adam(net.parameters(), lr=0.05)
for i in range(200):
    opt.zero_grad()
    loss = torch.nn.functional.binary_cross_entropy_with_logits(net(x).flatten(), y)
    loss.backward()
    opt.step()
pred = net(x).flatten().sigmoid().round()
print("XOR", pred.tolist(), "loss", loss.item())
assert torch.equal(pred, y)
